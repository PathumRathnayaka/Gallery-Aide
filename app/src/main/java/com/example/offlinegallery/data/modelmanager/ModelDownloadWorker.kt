package com.example.offlinegallery.data.modelmanager

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.offlinegallery.R
import com.example.offlinegallery.worker.PhotoIndexingScheduler
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import java.io.IOException

/**
 * Background WorkManager worker that downloads and verifies all required local AI models
 * sequentially using HTTP Range resumption and SHA-256 verification.
 */
@HiltWorker
class ModelDownloadWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val storageManager: ModelStorageManager,
    private val downloader: ResumableModelDownloader,
    private val indexingScheduler: PhotoIndexingScheduler
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        ensureNotificationChannel()

        if (!storageManager.hasSufficientStorageForRemaining()) {
            return Result.failure(
                workDataOf(KEY_ERROR to applicationContext.getString(R.string.model_storage_insufficient))
            )
        }

        val pending = ModelManifest.artifacts.filterNot { storageManager.isArtifactReady(it) }
        if (pending.isEmpty()) {
            storageManager.refreshSnapshot()
            indexingScheduler.scheduleIfReady()
            return Result.success()
        }

        for ((index, spec) in pending.withIndex()) {
            setForeground(
                createForegroundInfo(
                    title = spec.displayName,
                    progressPercent = 0,
                    artifactIndex = index + 1,
                    totalArtifacts = pending.size
                )
            )

            val partFile = storageManager.getPartFile(spec)
            try {
                val verifiedSha = downloader.downloadAndVerify(
                    spec = spec,
                    partFile = partFile,
                    onProgress = { downloaded, total ->
                        storageManager.updateArtifactState(
                            spec = spec,
                            status = ArtifactStatus.DOWNLOADING,
                            downloadedBytes = downloaded,
                            totalBytes = total
                        )
                        val percent = if (total > 0L) ((downloaded * 100) / total).toInt().coerceIn(0, 100) else 0
                        setProgressAsync(
                            workDataOf(
                                KEY_ARTIFACT_ID to spec.id,
                                KEY_PROGRESS_PERCENT to percent
                            )
                        )
                    },
                    onVerifying = {
                        val size = partFile.length()
                        storageManager.updateArtifactState(
                            spec = spec,
                            status = ArtifactStatus.VERIFYING,
                            downloadedBytes = size,
                            totalBytes = size
                        )
                    }
                )
                storageManager.markArtifactVerified(spec, verifiedSha)
            } catch (ce: CancellationException) {
                val currentBytes = partFile.takeIf { it.exists() }?.length() ?: 0L
                storageManager.updateArtifactState(
                    spec = spec,
                    status = ArtifactStatus.PAUSED,
                    downloadedBytes = currentBytes,
                    totalBytes = maxOf(spec.approxSizeBytes, currentBytes)
                )
                throw ce
            } catch (cve: ChecksumVerificationException) {
                storageManager.discardCorruptPart(spec, cve.message ?: "Checksum mismatch")
                return Result.retry()
            } catch (hde: HttpDownloadException) {
                val currentBytes = partFile.takeIf { it.exists() }?.length() ?: 0L
                storageManager.updateArtifactState(
                    spec = spec,
                    status = ArtifactStatus.ERROR,
                    downloadedBytes = currentBytes,
                    totalBytes = maxOf(spec.approxSizeBytes, currentBytes),
                    errorMessage = hde.message
                )
                return if (hde.isRetryable) Result.retry() else Result.failure(
                    workDataOf(KEY_ERROR to (hde.message ?: "Download error ${hde.statusCode}"))
                )
            } catch (ioe: IOException) {
                val currentBytes = partFile.takeIf { it.exists() }?.length() ?: 0L
                storageManager.updateArtifactState(
                    spec = spec,
                    status = ArtifactStatus.ERROR,
                    downloadedBytes = currentBytes,
                    totalBytes = maxOf(spec.approxSizeBytes, currentBytes),
                    errorMessage = ioe.message
                )
                return Result.retry()
            }
        }

        indexingScheduler.scheduleIfReady()
        return Result.success()
    }

    private fun createForegroundInfo(
        title: String,
        progressPercent: Int,
        artifactIndex: Int,
        totalArtifacts: Int
    ): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(applicationContext.getString(R.string.download_notification_title))
            .setContentText("$title ($artifactIndex/$totalArtifacts)")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progressPercent, progressPercent == 0)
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
                applicationContext.getString(R.string.download_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "model_download_work"
        const val KEY_ARTIFACT_ID = "artifact_id"
        const val KEY_PROGRESS_PERCENT = "progress_percent"
        const val KEY_ERROR = "error"

        private const val CHANNEL_ID = "offline_gallery_model_downloads"
        private const val NOTIFICATION_ID = 1001
    }
}
