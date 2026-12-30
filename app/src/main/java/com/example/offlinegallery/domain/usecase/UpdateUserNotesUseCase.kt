package com.example.offlinegallery.domain.usecase

import com.example.offlinegallery.data.local.db.PhotoDao
import com.example.offlinegallery.domain.repository.PhotoRepository
import com.example.offlinegallery.domain.repository.SearchRepository
import com.example.offlinegallery.ml.VectorMath
import com.example.offlinegallery.ml.embedding.TextEmbedder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Updates user-entered notes/tags on a photo, triggers FTS5 re-indexing via SQLite triggers,
 * and re-computes the dense `bge-small` embedding vector when the embedding model is available.
 */
class UpdateUserNotesUseCase @Inject constructor(
    private val photoRepository: PhotoRepository,
    private val photoDao: PhotoDao,
    private val textEmbedder: TextEmbedder,
    private val searchRepository: SearchRepository
) {
    suspend operator fun invoke(mediaStoreId: Long, notes: String?) {
        photoRepository.updateUserNotes(mediaStoreId = mediaStoreId, userNotes = notes)

        if (!textEmbedder.isModelAvailable()) return

        val updatedPhoto = withContext(Dispatchers.IO) {
            photoDao.getPhotoByIdOnce(mediaStoreId)
        } ?: return

        val searchableText = listOfNotNull(updatedPhoto.caption, updatedPhoto.userNotes, updatedPhoto.ocrText?.take(1200))
            .joinToString(" ")
            .trim()

        if (searchableText.isEmpty()) return

        runCatching {
            val vector = textEmbedder.embed(searchableText)
            val blob = VectorMath.toByteArray(vector)
            withContext(Dispatchers.IO) {
                photoDao.updateEmbedding(
                    mediaStoreId = mediaStoreId,
                    embedding = blob,
                    indexedAt = System.currentTimeMillis()
                )
            }
            searchRepository.invalidateVectorCache()
        }
    }
}
