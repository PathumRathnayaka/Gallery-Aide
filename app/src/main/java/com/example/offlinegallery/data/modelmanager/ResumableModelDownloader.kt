package com.example.offlinegallery.data.modelmanager

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/** Exception raised when an HTTP download returns a non-recoverable or transient status code. */
class HttpDownloadException(
    val statusCode: Int,
    message: String = "HTTP download failed with status $statusCode"
) : IOException(message) {
    val isRetryable: Boolean
        get() = statusCode == 408 || statusCode == 429 || statusCode >= 500
}

/** Exception raised when downloaded bytes fail SHA-256 verification. */
class ChecksumVerificationException(message: String) : IOException(message)

/**
 * Performs HTTP Range resumable downloads to `.part` files and validates SHA-256 checksums
 * before promoting artifacts into `filesDir/models/`.
 */
@Singleton
class ResumableModelDownloader @Inject constructor(
    private val okHttpClient: OkHttpClient
) {
    /**
     * Downloads [spec] to [partFile] (resuming from `partFile.length()` if supported by the server),
     * verifies integrity, and returns the verified SHA-256 hex digest.
     */
    suspend fun downloadAndVerify(
        spec: ModelArtifactSpec,
        partFile: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
        onVerifying: () -> Unit
    ): String = withContext(Dispatchers.IO) {
        partFile.parentFile?.mkdirs()

        val resumeOffset = if (partFile.exists()) partFile.length() else 0L
        var serverLfsSha256: String? = null
        var needsFreshRetry = false

        executeRangeRequest(spec.downloadUrl, resumeOffset).use { res ->
            when {
                res.code == 416 -> {
                    // Local .part offset is out of range for the remote file; restart cleanly.
                    partFile.delete()
                    needsFreshRetry = true
                }
                !res.isSuccessful -> throw HttpDownloadException(res.code)
                else -> {
                    serverLfsSha256 = Sha256Verifier.extractSha256FromEtag(
                        res.header("X-Linked-ETag") ?: res.header("ETag")
                    )
                    streamResponseToPartFile(
                        responseCode = res.code,
                        contentLength = res.body?.contentLength() ?: -1L,
                        bodyStream = res.body?.byteStream()
                            ?: throw IOException("Empty response body for ${spec.fileName}"),
                        partFile = partFile,
                        resumeOffset = resumeOffset,
                        approxSizeBytes = spec.approxSizeBytes,
                        onProgress = onProgress
                    )
                }
            }
        }

        if (needsFreshRetry) {
            executeRangeRequest(spec.downloadUrl, 0L).use { retryRes ->
                if (!retryRes.isSuccessful) {
                    throw HttpDownloadException(retryRes.code)
                }
                serverLfsSha256 = Sha256Verifier.extractSha256FromEtag(
                    retryRes.header("X-Linked-ETag") ?: retryRes.header("ETag")
                )
                streamResponseToPartFile(
                    responseCode = retryRes.code,
                    contentLength = retryRes.body?.contentLength() ?: -1L,
                    bodyStream = retryRes.body?.byteStream()
                        ?: throw IOException("Empty response body for ${spec.fileName}"),
                    partFile = partFile,
                    resumeOffset = 0L,
                    approxSizeBytes = spec.approxSizeBytes,
                    onProgress = onProgress
                )
            }
        }

        onVerifying()
        val verified = Sha256Verifier.verifyFile(
            file = partFile,
            expectedSha256 = spec.expectedSha256,
            serverLfsSha256 = serverLfsSha256
        ) ?: throw ChecksumVerificationException(
            "SHA-256 verification failed for ${spec.fileName}"
        )
        verified
    }

    private fun executeRangeRequest(url: String, offsetBytes: Long) =
        okHttpClient.newCall(
            Request.Builder()
                .url(url)
                .apply {
                    if (offsetBytes > 0L) {
                        header("Range", "bytes=$offsetBytes-")
                    }
                }
                .build()
        ).execute()

    private suspend fun streamResponseToPartFile(
        responseCode: Int,
        contentLength: Long,
        bodyStream: java.io.InputStream,
        partFile: File,
        resumeOffset: Long,
        approxSizeBytes: Long,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ) {
        val append = responseCode == 206 && resumeOffset > 0L
        var downloaded = if (append) resumeOffset else 0L
        val totalBytes = when {
            contentLength > 0L && append -> resumeOffset + contentLength
            contentLength > 0L -> contentLength
            else -> maxOf(approxSizeBytes, downloaded)
        }

        val buffer = ByteArray(STREAM_BUFFER_SIZE)
        var lastReportedBytes = downloaded
        var lastReportTimeMs = System.currentTimeMillis()

        onProgress(downloaded, totalBytes)

        try {
            bodyStream.use { input ->
                FileOutputStream(partFile, append).use { output ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read

                        val now = System.currentTimeMillis()
                        if (downloaded - lastReportedBytes >= PROGRESS_BYTE_STEP ||
                            now - lastReportTimeMs >= PROGRESS_TIME_STEP_MS
                        ) {
                            onProgress(downloaded, maxOf(totalBytes, downloaded))
                            lastReportedBytes = downloaded
                            lastReportTimeMs = now
                        }
                    }
                    output.fd.sync()
                }
            }
            onProgress(downloaded, maxOf(totalBytes, downloaded))
        } catch (ce: CancellationException) {
            throw ce
        }
    }

    private companion object {
        const val STREAM_BUFFER_SIZE = 64 * 1024
        const val PROGRESS_BYTE_STEP = 256 * 1024L
        const val PROGRESS_TIME_STEP_MS = 250L
    }
}
