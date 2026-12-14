package com.example.offlinegallery.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.offlinegallery.R
import com.example.offlinegallery.data.local.db.PhotoDao
import com.example.offlinegallery.data.local.db.entities.PhotoEntity
import com.example.offlinegallery.data.modelmanager.ModelStorageManager
import com.example.offlinegallery.data.preferences.UserPreferencesRepository
import com.example.offlinegallery.domain.repository.SearchRepository
import com.example.offlinegallery.ml.VectorMath
import com.example.offlinegallery.ml.embedding.TextEmbedder
import com.example.offlinegallery.ml.vlm.ImageCaptioner
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/**
 * Battery-aware background WorkManager worker implementing sequential micro-batch indexing:
 * 1. Load SmolVLM lazily -> caption micro-batch of 10 downsampled photos -> close SmolVLM.
 * 2. Load bge-small lazily -> embed those 10 captions -> save to Room + FTS5 -> close bge-small.
 */
@HiltWorker
class PhotoIndexingWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val photoDao: PhotoDao,
    private val storageManager: ModelStorageManager,
    private val preferencesRepository: UserPreferencesRepository,
    private val imageCaptioner: ImageCaptioner,
    private val textEmbedder: TextEmbedder,
    private val searchRepository: SearchRepository
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        ensureNotificationChannel()

        if (!storageManager.areAllModelsReady()) {
            return Result.success()
        }

        if (preferencesRepository.getSnapshot().indexingPaused) {
            return Result.success()
        }

        // Recover any rows stranded in PROCESSING from a previous killed process.
        photoDao.resetStuckProcessingToPending()

        while (!isStopped) {
            if (preferencesRepository.getSnapshot().indexingPaused) {
                break
            }

            val batch = photoDao.getNextPendingBatch(limit = MICRO_BATCH_SIZE)
            if (batch.isEmpty()) break

            val total = photoDao.observeTotalCount().first()
            val indexed = photoDao.observeIndexedCount().first()
            setForeground(createForegroundInfo(indexed = indexed, total = total))

            photoDao.markPhotosProcessing(batch.map { it.mediaStoreId })

            // Stage 1: Caption up to 10 images with SmolVLM, then immediately release VLM RAM.
            val captioned = try {
                captionMicroBatch(batch)
            } catch (ce: CancellationException) {
                photoDao.resetStuckProcessingToPending()
                throw ce
            } catch (ise: IllegalStateException) {
                // E.g. native libsmolvlm_jni.so not compiled/bundled yet.
                photoDao.resetStuckProcessingToPending()
                return Result.failure(workDataOf(KEY_ERROR to (ise.message ?: "VLM runtime unavailable")))
            } finally {
                imageCaptioner.close()
            }

            if (captioned.isEmpty()) {
                continue
            }

            // Stage 2: Embed those captions with bge-small, persist to Room, then release ONNX RAM.
            try {
                embedAndPersistBatch(captioned)
                searchRepository.invalidateVectorCache()
            } catch (ce: CancellationException) {
                photoDao.resetStuckProcessingToPending()
                throw ce
            } finally {
                textEmbedder.close()
            }
        }

        return Result.success()
    }

    private suspend fun captionMicroBatch(batch: List<PhotoEntity>): List<Pair<PhotoEntity, String>> {
        val results = ArrayList<Pair<PhotoEntity, String>>(batch.size)
        for (photo in batch) {
            if (isStopped || preferencesRepository.getSnapshot().indexingPaused) {
                photoDao.resetStuckProcessingToPending()
                break
            }
            val bitmap = decodeDownsampledBitmap(Uri.parse(photo.contentUri), MAX_DECODE_DIMENSION)
            if (bitmap == null) {
                photoDao.markPhotoFailed(photo.mediaStoreId)
                continue
            }
            try {
                val caption = imageCaptioner.generateCaption(bitmap)
                if (caption.isBlank()) {
                    photoDao.markPhotoFailed(photo.mediaStoreId)
                } else {
                    results.add(photo to caption)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (ise: IllegalStateException) {
                throw ise
            } catch (_: Exception) {
                photoDao.markPhotoFailed(photo.mediaStoreId)
            } finally {
                if (!bitmap.isRecycled) {
                    bitmap.recycle()
                }
            }
        }
        return results
    }

    private suspend fun embedAndPersistBatch(captioned: List<Pair<PhotoEntity, String>>) {
        val now = System.currentTimeMillis()
        for ((photo, caption) in captioned) {
            val searchableText = listOfNotNull(caption, photo.userNotes)
                .joinToString(" ")
                .trim()
            val embedding = textEmbedder.embed(searchableText)
            val blob = VectorMath.toByteArray(embedding)
            photoDao.saveIndexedPhoto(
                mediaStoreId = photo.mediaStoreId,
                caption = caption,
                embedding = blob,
                indexedAt = now
            )
        }
    }

    /** Decodes a photo directly to <= [maxDim]px in RAM without copying image files on disk. */
    private fun decodeDownsampledBitmap(uri: Uri, maxDim: Int): Bitmap? =
        runCatching {
            val resolver = applicationContext.contentResolver
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(resolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val width = info.size.width.coerceAtLeast(1)
                    val height = info.size.height.coerceAtLeast(1)
                    val scale = minOf(maxDim.toFloat() / width, maxDim.toFloat() / height, 1f)
                    decoder.setTargetSize(
                        (width * scale).toInt().coerceAtLeast(1),
                        (height * scale).toInt().coerceAtLeast(1)
                    )
                }
            } else {
                val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, boundsOpts) }
                val sampleSize = calculateInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, maxDim)
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
            }
        }.getOrNull()

    private fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var inSampleSize = 1
        while ((width / inSampleSize) > maxDim * 2 || (height / inSampleSize) > maxDim * 2) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    private fun createForegroundInfo(indexed: Int, total: Int): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(applicationContext.getString(R.string.indexing_notification_title))
            .setContentText(applicationContext.getString(R.string.indexing_status_format, indexed, total))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(total.coerceAtLeast(1), indexed.coerceAtMost(total), total == 0)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureNotificationChannel() {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                applicationContext.getString(R.string.indexing_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "photo_indexing_work"
        const val PERIODIC_WORK_NAME = "photo_indexing_periodic_work"
        const val KEY_ERROR = "indexing_error"
        const val MICRO_BATCH_SIZE = 10
        private const val MAX_DECODE_DIMENSION = 512
        private const val CHANNEL_ID = "offline_gallery_photo_indexing"
        private const val NOTIFICATION_ID = 1002
    }
}
