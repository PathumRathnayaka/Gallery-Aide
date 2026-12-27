package com.example.offlinegallery.domain.repository

import com.example.offlinegallery.domain.model.IndexingStats
import com.example.offlinegallery.domain.model.PhotoItem
import com.example.offlinegallery.domain.model.SyncResult
import kotlinx.coroutines.flow.Flow

/** Contract for observing local gallery photos and synchronizing with MediaStore. */
interface PhotoRepository {
    fun observePhotos(): Flow<List<PhotoItem>>
    fun observePhoto(mediaStoreId: Long): Flow<PhotoItem?>
    fun observeIndexingStats(): Flow<IndexingStats>
    suspend fun updateUserNotes(mediaStoreId: Long, userNotes: String?)
    suspend fun removeDeletedPhotos(mediaStoreIds: List<Long>)
    suspend fun syncGallery(): SyncResult
}
