package com.example.offlinegallery.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.offlinegallery.R
import com.example.offlinegallery.MainActivity
import com.example.offlinegallery.data.local.db.PhotoDao
import com.example.offlinegallery.data.local.db.entities.PhotoEntity
import com.example.offlinegallery.data.modelmanager.ModelStorageManager
import com.example.offlinegallery.data.preferences.UserPreferencesRepository
import com.example.offlinegallery.domain.repository.SearchRepository
import com.example.offlinegallery.ml.VectorMath
import com.example.offlinegallery.ml.embedding.TextEmbedder
import com.example.offlinegallery.ml.vlm.ImageCaptioner
import com.example.offlinegallery.ml.ocr.OfflineTextRecognizer
import com.example.offlinegallery.ml.ocr.OcrText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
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
    private val ocr: OfflineTextRecognizer,
    private val searchRepository: SearchRepository
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        if (!workerLock.tryLock()) return Result.retry()
        return try {
            ensureNotificationChannel()
            runIndexingWork()
        } catch (ce: CancellationException) {
            Log.w(TAG, "Photo indexing was cancelled", ce)
            resetProcessingAfterFailure()
            throw ce
        } catch (e: Exception) {
            Log.e(TAG, "Photo indexing worker failed", e)
            resetProcessingAfterFailure()
            Result.failure(workDataOf(KEY_ERROR to describeFailure(e)))
        } catch (e: LinkageError) {
            Log.e(TAG, "Photo indexing native runtime failed to link", e)
            resetProcessingAfterFailure()
            Result.failure(workDataOf(KEY_ERROR to describeFailure(e)))
        } finally {
            closeEngine("OCR", ocr::close)
            closeEngine("VLM", imageCaptioner::close)
            closeEngine("embedding", textEmbedder::close)
            workerLock.unlock()
        }
    }

    private suspend fun runIndexingWork(): Result {
        if (preferencesRepository.getSnapshot().indexingPaused) {
            Log.i(TAG, "Skipping indexing because indexing is paused")
            return Result.success()
        }

        // Recover any rows stranded in PROCESSING from a previous killed process.
        photoDao.resetStuckProcessingToPending()
        setForeground(createForegroundInfo(photoDao.observeIndexedCount().first(), photoDao.observeTotalCount().first()))

        while (!isStopped) {
            if (preferencesRepository.getSnapshot().indexingPaused) {
                break
            }

            val ocrBatch = photoDao.getOcrBatch(OCR_BATCH_SIZE)
            if (ocrBatch.isNotEmpty()) {
                publishIndexingProgress(photoDao.observeIndexedCount().first(), photoDao.observeTotalCount().first(), STAGE_OCR)
            }
            for (photo in ocrBatch) {
                currentCoroutineContext().ensureActive()
                if (isStopped || preferencesRepository.getSnapshot().indexingPaused) break
                try {
                    val bitmap = withContext(Dispatchers.IO) {
                        decodeDownsampledBitmap(Uri.parse(photo.contentUri), OCR_MAX_DIMENSION)
                    } ?: error("Unable to decode image for OCR")
                    val text = try {
                        OcrText.clean(ocr.recognize(bitmap)).takeIf { it.isNotBlank() }
                    } finally {
                        if (!bitmap.isRecycled) bitmap.recycle()
                    }
                    currentCoroutineContext().ensureActive()
                    photoDao.saveOcr(photo.mediaStoreId, text, text?.let(OcrText::normalized))
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    Log.w(TAG, "OCR failed for photo id=${photo.mediaStoreId}", e)
                    photoDao.recordOcrFailure(photo.mediaStoreId)
                }
            }

            if (!storageManager.areAllModelsReady()) {
                if (ocrBatch.isEmpty()) break
                continue
            }
            val batch = photoDao.getNextPendingBatch(limit = MICRO_BATCH_SIZE)
            if (batch.isEmpty() && ocrBatch.isNotEmpty()) continue
            if (batch.isEmpty()) break

            val total = photoDao.observeTotalCount().first()
            val indexed = photoDao.observeIndexedCount().first()
            setForeground(createForegroundInfo(indexed = indexed, total = total))
            publishIndexingProgress(indexed, total, STAGE_CAPTIONING)

            photoDao.markPhotosProcessing(batch.map { it.mediaStoreId })

            // Stage 1: Caption up to 10 images with SmolVLM, then immediately release VLM RAM.
            val captioned = try {
                captionMicroBatch(batch)
            } catch (ce: CancellationException) {
                photoDao.resetStuckProcessingToPending()
                throw ce
            } finally {
                closeEngine("VLM", imageCaptioner::close)
            }

            if (captioned.isEmpty()) {
                continue
            }

            // Stage 2: Embed those captions with bge-small, persist to Room, then release ONNX RAM.
            try {
                publishIndexingProgress(indexed, total, STAGE_EMBEDDING)
                embedAndPersistBatch(captioned, total)
                searchRepository.invalidateVectorCache()
            } catch (ce: CancellationException) {
                photoDao.resetStuckProcessingToPending()
                throw ce
            } finally {
                closeEngine("embedding", textEmbedder::close)
            }
        }

        if (isStopped) {
            Log.w(TAG, "WorkManager stopped PhotoIndexingWorker; pending work will be recovered on the next run")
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
            if (!photo.caption.isNullOrBlank()) {
                results.add(photo to photo.caption)
                continue
            }
            val bitmap = withContext(Dispatchers.IO) {
                decodeDownsampledBitmap(Uri.parse(photo.contentUri), MAX_DECODE_DIMENSION)
            }
            if (bitmap == null) {
                Log.e(TAG, "Bitmap decoder returned null for photo id=${photo.mediaStoreId}, uri=${photo.contentUri}")
                photoDao.markPhotoFailed(photo.mediaStoreId)
                continue
            }
            try {
                val caption = imageCaptioner.generateCaption(bitmap)
                if (caption.isBlank()) {
                    Log.e(TAG, "SmolVLM returned an empty caption for photo id=${photo.mediaStoreId}, name=${photo.displayName}")
                    photoDao.markPhotoFailed(photo.mediaStoreId)
                } else {
                    results.add(photo to caption)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: IllegalStateException) {
                Log.e(TAG, "VLM runtime failed while captioning photo id=${photo.mediaStoreId}, name=${photo.displayName}", e)
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Captioning photo id=${photo.mediaStoreId}, name=${photo.displayName} failed", e)
                photoDao.markPhotoFailed(photo.mediaStoreId)
            } finally {
                if (!bitmap.isRecycled) {
                    bitmap.recycle()
                }
            }
        }
        return results
    }

    private suspend fun embedAndPersistBatch(captioned: List<Pair<PhotoEntity, String>>, total: Int) {
        val now = System.currentTimeMillis()
        for ((photo, caption) in captioned) {
            val searchableText = listOfNotNull(caption, photo.userNotes, photo.ocrText?.take(OCR_EMBED_CHARS))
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
            val indexed = photoDao.observeIndexedCount().first()
            publishIndexingProgress(indexed, total, STAGE_EMBEDDING)
        }
    }

    private suspend fun publishIndexingProgress(indexed: Int, total: Int, stage: String) {
        setForeground(createForegroundInfo(indexed, total))
        setProgress(
            workDataOf(
                KEY_PROGRESS_INDEXED to indexed,
                KEY_PROGRESS_TOTAL to total,
                KEY_PROGRESS_STAGE to stage
            )
        )
    }

    /** Decodes a photo directly to <= [maxDim]px in RAM without copying image files on disk. */
    private fun decodeDownsampledBitmap(uri: Uri, maxDim: Int): Bitmap? = try {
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
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decode image uri=$uri", e)
            null
        }

    private suspend fun resetProcessingAfterFailure() {
        try {
            photoDao.resetStuckProcessingToPending()
        } catch (resetError: Exception) {
            Log.e(TAG, "Failed to reset PROCESSING photos after worker failure", resetError)
        }
    }

    private inline fun closeEngine(name: String, close: () -> Unit) {
        try {
            close()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to close $name engine", e)
        }
    }

    private fun describeFailure(error: Throwable): String {
        val root = generateSequence(error) { it.cause }.last()
        val message = root.message?.takeIf { it.isNotBlank() } ?: root.javaClass.simpleName
        return "${error.javaClass.simpleName}: $message".take(MAX_ERROR_LENGTH)
    }

    private fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var inSampleSize = 1
        while ((width / inSampleSize) > maxDim * 2 || (height / inSampleSize) > maxDim * 2) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    private fun createForegroundInfo(indexed: Int, total: Int): ForegroundInfo {
        val openApp = PendingIntent.getActivity(
            applicationContext, 0,
            Intent(applicationContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pause = PendingIntent.getBroadcast(
            applicationContext, NOTIFICATION_ID,
            Intent(applicationContext, IndexingNotificationReceiver::class.java)
                .setAction(IndexingNotificationReceiver.ACTION_PAUSE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(applicationContext.getString(R.string.indexing_notification_title))
            .setContentText(applicationContext.getString(R.string.indexing_status_format, indexed, total))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp)
            .addAction(0, applicationContext.getString(R.string.model_download_pause), pause)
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
        private val workerLock = Mutex()
        const val UNIQUE_WORK_NAME = "photo_indexing_work"
        const val PERIODIC_WORK_NAME = "photo_indexing_periodic_work"
        const val KEY_ERROR = "indexing_error"
        const val KEY_PROGRESS_INDEXED = "indexing_progress_indexed"
        const val KEY_PROGRESS_TOTAL = "indexing_progress_total"
        const val KEY_PROGRESS_STAGE = "indexing_progress_stage"
        const val MICRO_BATCH_SIZE = 10
        private const val MAX_DECODE_DIMENSION = 512
        private const val OCR_MAX_DIMENSION = 1600
        private const val OCR_BATCH_SIZE = 3
        private const val OCR_EMBED_CHARS = 1200
        private const val CHANNEL_ID = "offline_gallery_photo_indexing"
        private const val NOTIFICATION_ID = 1002
        private const val TAG = "PhotoIndexingWorker"
        private const val MAX_ERROR_LENGTH = 2_000
        private const val STAGE_CAPTIONING = "Captioning photos"
        private const val STAGE_OCR = "Reading text from images"
        private const val STAGE_EMBEDDING = "Building search vectors"
    }
}
