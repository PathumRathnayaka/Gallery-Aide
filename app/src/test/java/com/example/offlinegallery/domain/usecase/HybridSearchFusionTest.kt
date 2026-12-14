package com.example.offlinegallery.domain.usecase

import com.example.offlinegallery.data.local.db.entities.PhotoFtsMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HybridSearchFusionTest {

    @Test
    fun `fuses normalized FTS5 BM25 and cosine similarity scores with 0_4 and 0_6 weights`() {
        val ftsMatches = listOf(
            PhotoFtsMatch(mediaStoreId = 1L, bm25Score = -4.0), // best lexical -> 1.0
            PhotoFtsMatch(mediaStoreId = 2L, bm25Score = -2.0)  // half lexical -> 0.5
        )
        val semanticScores = mapOf(
            1L to 0.50f, // 0.4*1.0 + 0.6*0.5 = 0.70
            2L to 0.90f, // 0.4*0.5 + 0.6*0.9 = 0.74 (wins!)
            3L to 0.45f, // 0.4*0.0 + 0.6*0.45 = 0.27 (>= 0.25)
            4L to 0.10f  // 0.06 (< 0.25 threshold -> filtered out)
        )

        val fused = fuseHybridScores(
            ftsMatches = ftsMatches,
            semanticScores = semanticScores,
            semanticAvailable = true
        )

        assertEquals(listOf(2L, 1L, 3L), fused.map { it.mediaStoreId })
        assertEquals(0.74f, fused[0].finalScore, 1e-5f)
        assertEquals(0.70f, fused[1].finalScore, 1e-5f)
        assertEquals(0.27f, fused[2].finalScore, 1e-5f)
    }

    @Test
    fun `falls back to lexical FTS scores when semantic model is unavailable`() {
        val ftsMatches = listOf(
            PhotoFtsMatch(mediaStoreId = 10L, bm25Score = -5.0),
            PhotoFtsMatch(mediaStoreId = 20L, bm25Score = -2.5)
        )

        val fused = fuseHybridScores(
            ftsMatches = ftsMatches,
            semanticScores = emptyMap(),
            semanticAvailable = false
        )

        assertEquals(listOf(10L, 20L), fused.map { it.mediaStoreId })
        assertTrue(fused[0].finalScore > fused[1].finalScore)
        assertEquals(1.0f, fused[0].finalScore, 1e-5f)
    }
}
