package com.example.offlinegallery.data.modelmanager

/** Logical grouping of on-device AI artifacts required for offline indexing & search. */
enum class ModelGroup {
    VLM_SMOLVLM,
    EMBEDDING_BGE_SMALL
}

/**
 * Immutable descriptor for a single downloadable model artifact.
 *
 * @property id Stable identifier used for progress reporting and WorkManager payloads.
 * @property group Parent model family shown in the setup UI.
 * @property displayName Human-readable artifact label.
 * @property fileName Target filename inside `context.filesDir/models/`.
 * @property downloadUrl Direct HTTPS download URL supporting HTTP Range requests.
 * @property approxSizeBytes Approximate file size used for storage preflight checks & UI estimates.
 * @property expectedSha256 Optional pinned lowercase 64-char SHA-256 digest. When null, the
 *   downloader falls back to validating any 64-char SHA-256 `X-Linked-ETag` LFS header if present.
 */
data class ModelArtifactSpec(
    val id: String,
    val group: ModelGroup,
    val displayName: String,
    val fileName: String,
    val downloadUrl: String,
    val approxSizeBytes: Long,
    val expectedSha256: String? = null
)

/** Central manifest of on-device models provisioned during first-run setup. */
object ModelManifest {

    const val MODELS_DIR_NAME = "models"
    const val PART_SUFFIX = ".part"
    const val SHA_SUFFIX = ".sha256"
    const val STORAGE_SAFETY_BUFFER_BYTES = 100L * 1024L * 1024L // 100 MB safety margin

    val artifacts: List<ModelArtifactSpec> = listOf(
        ModelArtifactSpec(
            id = "smolvlm_256m_q8",
            group = ModelGroup.VLM_SMOLVLM,
            displayName = "SmolVLM-256M Instruct (Q8_0)",
            fileName = "SmolVLM-256M-Instruct-Q8_0.gguf",
            downloadUrl = "https://huggingface.co/ggml-org/SmolVLM-256M-Instruct-GGUF/resolve/main/SmolVLM-256M-Instruct-Q8_0.gguf?download=true",
            approxSizeBytes = 175L * 1024L * 1024L
        ),
        ModelArtifactSpec(
            id = "smolvlm_256m_mmproj",
            group = ModelGroup.VLM_SMOLVLM,
            displayName = "SmolVLM-256M Vision Projector (Q8_0)",
            fileName = "mmproj-SmolVLM-256M-Instruct-Q8_0.gguf",
            downloadUrl = "https://huggingface.co/ggml-org/SmolVLM-256M-Instruct-GGUF/resolve/main/mmproj-SmolVLM-256M-Instruct-Q8_0.gguf?download=true",
            approxSizeBytes = 104L * 1024L * 1024L
        ),
        ModelArtifactSpec(
            id = "bge_small_onnx_q8",
            group = ModelGroup.EMBEDDING_BGE_SMALL,
            displayName = "bge-small-en-v1.5 (INT8 ONNX)",
            fileName = "bge-small-en-v1.5-q8.onnx",
            downloadUrl = "https://huggingface.co/Xenova/bge-small-en-v1.5/resolve/main/onnx/model_quantized.onnx?download=true",
            approxSizeBytes = 34L * 1024L * 1024L
        ),
        ModelArtifactSpec(
            id = "bge_small_tokenizer",
            group = ModelGroup.EMBEDDING_BGE_SMALL,
            displayName = "bge-small Tokenizer",
            fileName = "bge-tokenizer.json",
            downloadUrl = "https://huggingface.co/Xenova/bge-small-en-v1.5/resolve/main/tokenizer.json?download=true",
            approxSizeBytes = 700L * 1024L
        )
    )

    val totalApproxSizeBytes: Long
        get() = artifacts.sumOf { it.approxSizeBytes }
}
