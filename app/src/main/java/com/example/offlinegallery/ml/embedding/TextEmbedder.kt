package com.example.offlinegallery.ml.embedding

/** Interface for computing L2-normalized 384-dim dense embeddings from text. */
interface TextEmbedder : AutoCloseable {
    fun isModelAvailable(): Boolean
    suspend fun embed(text: String): FloatArray
    suspend fun embedBatch(texts: List<String>): List<FloatArray>
}
