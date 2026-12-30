package com.example.offlinegallery.domain.repository

import com.example.offlinegallery.data.local.db.entities.PhotoFtsMatch
import com.example.offlinegallery.domain.model.PhotoItem

/** Contract for hybrid FTS5 lexical search and cached dense vector similarity scoring. */
interface SearchRepository {
    suspend fun warmVectorCache()
    fun invalidateVectorCache()
    suspend fun findExactOcrMatches(normalized: String, limit: Int): List<Long>
    suspend fun searchFts(ftsMatchExpression: String, limit: Int = 200): List<PhotoFtsMatch>
    suspend fun scoreAllVectors(queryEmbedding: FloatArray): Map<Long, Float>
    suspend fun getPhotosByIds(ids: List<Long>): Map<Long, PhotoItem>
}
