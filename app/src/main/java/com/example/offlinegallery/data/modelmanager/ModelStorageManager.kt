package com.example.offlinegallery.data.modelmanager

import android.content.Context
import android.os.StatFs
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Lifecycle state of an individual downloadable model file. */
enum class ArtifactStatus {
    NOT_DOWNLOADED,
    DOWNLOADING,
    PAUSED,
    VERIFYING,
    READY,
    ERROR
}

/** Snapshot of one model artifact's storage and download progress. */
data class ModelArtifactState(
    val spec: ModelArtifactSpec,
    val status: ArtifactStatus,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val errorMessage: String? = null
) {
    val progress: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
}

/** Aggregate storage and readiness snapshot for all models. */
data class ModelProvisioningSnapshot(
    val artifacts: List<ModelArtifactState>,
    val freeStorageBytes: Long,
    val requiredRemainingBytes: Long,
    val hasSufficientStorage: Boolean,
    val allModelsReady: Boolean
)

/**
 * Manages internal private storage (`context.filesDir/models/`), `.part` staging files,
 * storage space preflight checks, and verified `.sha256` markers.
 */
@Singleton
class ModelStorageManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val modelsDir: File
        get() = File(context.filesDir, ModelManifest.MODELS_DIR_NAME).apply { mkdirs() }

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeStates = mutableMapOf<String, ModelArtifactState>()
    private val _snapshot = MutableStateFlow(
        ModelProvisioningSnapshot(
            artifacts = ModelManifest.artifacts.map { spec ->
                ModelArtifactState(
                    spec = spec,
                    status = ArtifactStatus.NOT_DOWNLOADED,
                    downloadedBytes = 0L,
                    totalBytes = spec.approxSizeBytes
                )
            },
            freeStorageBytes = 0L,
            requiredRemainingBytes = ModelManifest.totalApproxSizeBytes,
            hasSufficientStorage = true,
            allModelsReady = false
        )
    )
    val snapshot: StateFlow<ModelProvisioningSnapshot> = _snapshot.asStateFlow()

    init {
        ioScope.launch {
            refreshSnapshot()
        }
    }

    fun getFinalFile(spec: ModelArtifactSpec): File = File(modelsDir, spec.fileName)

    fun getPartFile(spec: ModelArtifactSpec): File = File(modelsDir, spec.fileName + ModelManifest.PART_SUFFIX)

    fun getShaMarkerFile(spec: ModelArtifactSpec): File = File(modelsDir, spec.fileName + ModelManifest.SHA_SUFFIX)

    /** Returns true only when the final file exists, is non-empty, and has a `.sha256` marker. */
    fun isArtifactReady(spec: ModelArtifactSpec): Boolean {
        val file = getFinalFile(spec)
        val marker = getShaMarkerFile(spec)
        return file.exists() && file.length() > 0L && marker.exists()
    }

    fun areAllModelsReady(): Boolean = ModelManifest.artifacts.all { isArtifactReady(it) }

    /** Returns free internal storage bytes available under `context.filesDir`. */
    fun getAvailableStorageBytes(): Long {
        val dir = context.filesDir
        if (!dir.exists()) dir.mkdirs()
        val statFs = StatFs(dir.absolutePath)
        return statFs.availableBytes
    }

    /** Estimates remaining bytes needed to complete all unverified artifacts. */
    fun getRemainingBytesRequired(): Long =
        ModelManifest.artifacts.sumOf { spec ->
            if (isArtifactReady(spec)) {
                0L
            } else {
                val downloaded = getPartFile(spec).takeIf { it.exists() }?.length() ?: 0L
                (spec.approxSizeBytes - downloaded).coerceAtLeast(0L)
            }
        }

    fun hasSufficientStorageForRemaining(): Boolean =
        getAvailableStorageBytes() >= getRemainingBytesRequired() + ModelManifest.STORAGE_SAFETY_BUFFER_BYTES

    /** Promotes a verified `.part` file into the final model path and persists its `.sha256` marker. */
    fun markArtifactVerified(spec: ModelArtifactSpec, verifiedSha256: String) {
        val partFile = getPartFile(spec)
        val finalFile = getFinalFile(spec)
        if (finalFile.exists()) {
            finalFile.delete()
        }
        check(partFile.renameTo(finalFile)) {
            "Failed to promote ${partFile.name} to ${finalFile.name}"
        }
        getShaMarkerFile(spec).writeText(verifiedSha256)
        updateArtifactState(
            spec = spec,
            status = ArtifactStatus.READY,
            downloadedBytes = finalFile.length(),
            totalBytes = finalFile.length(),
            errorMessage = null
        )
    }

    /** Clears corrupted `.part` files when a checksum mismatch occurs. */
    fun discardCorruptPart(spec: ModelArtifactSpec, reason: String) {
        getPartFile(spec).delete()
        updateArtifactState(
            spec = spec,
            status = ArtifactStatus.ERROR,
            downloadedBytes = 0L,
            totalBytes = spec.approxSizeBytes,
            errorMessage = reason
        )
    }

    fun updateArtifactState(
        spec: ModelArtifactSpec,
        status: ArtifactStatus,
        downloadedBytes: Long,
        totalBytes: Long,
        errorMessage: String? = null
    ) {
        synchronized(activeStates) {
            activeStates[spec.id] = ModelArtifactState(
                spec = spec,
                status = status,
                downloadedBytes = downloadedBytes,
                totalBytes = totalBytes.coerceAtLeast(1L),
                errorMessage = errorMessage
            )
            _snapshot.value = buildSnapshot()
        }
    }

    fun refreshSnapshot() {
        synchronized(activeStates) {
            _snapshot.value = buildSnapshot()
        }
    }

    private fun buildSnapshot(): ModelProvisioningSnapshot {
        val states = ModelManifest.artifacts.map { spec ->
            val inMemory = activeStates[spec.id]
            when {
                isArtifactReady(spec) -> {
                    val size = getFinalFile(spec).length()
                    ModelArtifactState(
                        spec = spec,
                        status = ArtifactStatus.READY,
                        downloadedBytes = size,
                        totalBytes = size
                    )
                }
                inMemory != null -> inMemory
                getPartFile(spec).exists() -> {
                    val partSize = getPartFile(spec).length()
                    ModelArtifactState(
                        spec = spec,
                        status = ArtifactStatus.PAUSED,
                        downloadedBytes = partSize,
                        totalBytes = maxOf(spec.approxSizeBytes, partSize)
                    )
                }
                else -> ModelArtifactState(
                    spec = spec,
                    status = ArtifactStatus.NOT_DOWNLOADED,
                    downloadedBytes = 0L,
                    totalBytes = spec.approxSizeBytes
                )
            }
        }
        val freeBytes = getAvailableStorageBytes()
        val remainingBytes = getRemainingBytesRequired()
        return ModelProvisioningSnapshot(
            artifacts = states,
            freeStorageBytes = freeBytes,
            requiredRemainingBytes = remainingBytes,
            hasSufficientStorage = freeBytes >= remainingBytes + ModelManifest.STORAGE_SAFETY_BUFFER_BYTES,
            allModelsReady = states.all { it.status == ArtifactStatus.READY }
        )
    }
}
