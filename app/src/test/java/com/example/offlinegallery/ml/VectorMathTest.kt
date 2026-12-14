package com.example.offlinegallery.ml

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.sqrt

class VectorMathTest {

    @Test
    fun `l2Normalize produces unit norm and preserves zero vector safely`() {
        val vec = floatArrayOf(3f, 4f)
        val normVec = VectorMath.l2Normalize(vec)
        assertEquals(0.6f, normVec[0], 1e-5f)
        assertEquals(0.8f, normVec[1], 1e-5f)

        val zero = FloatArray(4)
        assertArrayEquals(zero, VectorMath.l2Normalize(zero), 1e-6f)
    }

    @Test
    fun `dotProduct matches unrolled cosine similarity on 384 dims`() {
        val a = VectorMath.l2Normalize(FloatArray(VectorMath.EMBEDDING_DIM) { (it + 1).toFloat() })
        val b = VectorMath.l2Normalize(FloatArray(VectorMath.EMBEDDING_DIM) { (it + 1).toFloat() })
        assertEquals(1.0f, VectorMath.dotProduct(a, b), 1e-4f)

        val orthoA = floatArrayOf(1f, 0f, 0f, 0f, 0f)
        val orthoB = floatArrayOf(0f, 1f, 0f, 0f, 0f)
        assertEquals(0.0f, VectorMath.dotProduct(orthoA, orthoB), 1e-6f)
    }

    @Test
    fun `toByteArray and toFloatArray round trip 384 floats in 1536 bytes`() {
        val original = FloatArray(VectorMath.EMBEDDING_DIM) { i ->
            (i - 100) / sqrt(VectorMath.EMBEDDING_DIM.toFloat())
        }
        val bytes = VectorMath.toByteArray(original)
        assertEquals(VectorMath.EMBEDDING_BYTE_SIZE, bytes.size)

        val decoded = VectorMath.toFloatArray(bytes)
        assertArrayEquals(original, decoded, 1e-6f)
    }
}
