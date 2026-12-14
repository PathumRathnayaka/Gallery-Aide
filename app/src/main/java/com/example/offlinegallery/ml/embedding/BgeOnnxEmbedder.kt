package com.example.offlinegallery.ml.embedding

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.example.offlinegallery.data.modelmanager.ModelManifest
import com.example.offlinegallery.data.modelmanager.ModelStorageManager
import com.example.offlinegallery.ml.VectorMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.LongBuffer
import javax.inject.Inject
import javax.inject.Singleton

/**
 * ONNX Runtime Mobile wrapper around quantized `BAAI/bge-small-en-v1.5`.
 * Lazily loads native ONNX session & tokenizer and releases them on [close]
 * so RAM is never shared unnecessarily with the VLM during background indexing.
 */
@Singleton
class BgeOnnxEmbedder @Inject constructor(
    private val storageManager: ModelStorageManager
) : TextEmbedder {

    private val lock = Mutex()
    private var ortEnv: OrtEnvironment? = null
    private var ortSession: OrtSession? = null
    private var tokenizer: BertWordPieceTokenizer? = null

    private val modelSpec = ModelManifest.artifacts.first { it.id == "bge_small_onnx_q8" }
    private val tokenizerSpec = ModelManifest.artifacts.first { it.id == "bge_small_tokenizer" }

    override fun isModelAvailable(): Boolean =
        storageManager.isArtifactReady(modelSpec) && storageManager.isArtifactReady(tokenizerSpec)

    override suspend fun embed(text: String): FloatArray = withContext(Dispatchers.Default) {
        lock.withLock {
            ensureLoaded()
            runInferenceLocked(text)
        }
    }

    override suspend fun embedBatch(texts: List<String>): List<FloatArray> = withContext(Dispatchers.Default) {
        if (texts.isEmpty()) return@withContext emptyList()
        lock.withLock {
            ensureLoaded()
            texts.map { text -> runInferenceLocked(text) }
        }
    }

    override fun close() {
        ortSession?.close()
        ortSession = null
        ortEnv?.close()
        ortEnv = null
        tokenizer = null
    }

    private fun ensureLoaded() {
        if (ortSession != null && tokenizer != null) return

        check(isModelAvailable()) {
            "bge-small model and tokenizer are not downloaded yet."
        }

        val modelFile = storageManager.getFinalFile(modelSpec)
        val tokenizerFile = storageManager.getFinalFile(tokenizerSpec)

        val env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }

        ortEnv = env
        ortSession = env.createSession(modelFile.absolutePath, opts)
        tokenizer = BertWordPieceTokenizer.fromFile(tokenizerFile)
    }

    private fun runInferenceLocked(text: String): FloatArray {
        val env = checkNotNull(ortEnv)
        val session = checkNotNull(ortSession)
        val tok = checkNotNull(tokenizer)

        val encoded = tok.tokenize(text)
        val shape = longArrayOf(1L, encoded.inputIds.size.toLong())

        val createdTensors = mutableListOf<OnnxTensor>()
        return try {
            val inputs = HashMap<String, OnnxTensor>(3)
            val inputNames = session.inputNames

            if ("input_ids" in inputNames) {
                val tensor = OnnxTensor.createTensor(env, LongBuffer.wrap(encoded.inputIds), shape)
                createdTensors.add(tensor)
                inputs["input_ids"] = tensor
            }
            if ("attention_mask" in inputNames) {
                val tensor = OnnxTensor.createTensor(env, LongBuffer.wrap(encoded.attentionMask), shape)
                createdTensors.add(tensor)
                inputs["attention_mask"] = tensor
            }
            if ("token_type_ids" in inputNames) {
                val tensor = OnnxTensor.createTensor(env, LongBuffer.wrap(encoded.tokenTypeIds), shape)
                createdTensors.add(tensor)
                inputs["token_type_ids"] = tensor
            }

            session.run(inputs).use { result ->
                val rawOutput = result[0].value
                val clsVector = extractClsEmbedding(rawOutput)
                VectorMath.l2Normalize(clsVector)
            }
        } finally {
            createdTensors.forEach { it.close() }
        }
    }

    private fun extractClsEmbedding(outputValue: Any?): FloatArray {
        @Suppress("UNCHECKED_CAST")
        return when (outputValue) {
            // [1, seq_len, 384] -> BGE v1.5 uses [CLS] token at index 0
            is Array<*> -> {
                val firstBatch = outputValue.firstOrNull()
                when (firstBatch) {
                    is FloatArray -> firstBatch.copyOf()
                    is Array<*> -> (firstBatch.firstOrNull() as? FloatArray)?.copyOf()
                        ?: FloatArray(VectorMath.EMBEDDING_DIM)
                    else -> FloatArray(VectorMath.EMBEDDING_DIM)
                }
            }
            is FloatArray -> outputValue.copyOf()
            else -> FloatArray(VectorMath.EMBEDDING_DIM)
        }
    }
}
