package com.example.offlinegallery.ml

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/** High-speed vector normalization, cosine dot-product, and Room BLOB serialization utilities. */
object VectorMath {

    const val EMBEDDING_DIM = 384
    const val EMBEDDING_BYTE_SIZE = EMBEDDING_DIM * Float.SIZE_BYTES // 1,536 bytes

    /** Returns an L2-normalized copy of [vector] (or all zeros if norm is zero). */
    fun l2Normalize(vector: FloatArray): FloatArray {
        var sumSq = 0.0
        for (v in vector) {
            sumSq += v * v
        }
        val norm = sqrt(sumSq).toFloat()
        if (norm <= 1e-12f) return FloatArray(vector.size)
        val invNorm = 1f / norm
        return FloatArray(vector.size) { i -> vector[i] * invNorm }
    }

    /**
     * Computes dot product (equivalent to cosine similarity for L2-normalized vectors)
     * using a 4-way unrolled loop to stay under 15 ms across 5,000+ vectors.
     */
    fun dotProduct(a: FloatArray, b: FloatArray): Float {
        val len = minOf(a.size, b.size)
        var sum0 = 0f
        var sum1 = 0f
        var sum2 = 0f
        var sum3 = 0f

        var i = 0
        val limit = len - (len % 4)
        while (i < limit) {
            sum0 += a[i] * b[i]
            sum1 += a[i + 1] * b[i + 1]
            sum2 += a[i + 2] * b[i + 2]
            sum3 += a[i + 3] * b[i + 3]
            i += 4
        }
        var tail = 0f
        while (i < len) {
            tail += a[i] * b[i]
            i++
        }
        return (sum0 + sum1) + (sum2 + sum3) + tail
    }

    /** Serializes a float vector into a little-endian [ByteArray] for SQLite BLOB storage. */
    fun toByteArray(vector: FloatArray): ByteArray {
        val buffer = ByteBuffer.allocate(vector.size * Float.SIZE_BYTES)
            .order(ByteOrder.LITTLE_ENDIAN)
        for (value in vector) {
            buffer.putFloat(value)
        }
        return buffer.array()
    }

    /** Deserializes a little-endian [ByteArray] BLOB back into a [FloatArray]. */
    fun toFloatArray(bytes: ByteArray): FloatArray {
        val count = bytes.size / Float.SIZE_BYTES
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(count) { buffer.getFloat() }
    }
}
