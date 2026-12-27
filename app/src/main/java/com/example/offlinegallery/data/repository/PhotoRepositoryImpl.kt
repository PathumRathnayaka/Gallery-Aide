package com.example.offlinegallery.data.repository

import com.example.offlinegallery.data.local.db.ExistingPhotoMeta
import com.example.offlinegallery.data.local.db.PhotoDao
import com.example.offlinegallery.data.local.db.entities.PhotoEntity
import com.example.offlinegallery.data.local.mediastore.MediaStorePhoto
import com.example.offlinegallery.data.local.mediastore.MediaStoreScanner
import com.example.offlinegallery.domain.model.IndexStatus
import com.example.offlinegallery.domain.model.IndexingStats
import com.example.offlinegallery.domain.model.PhotoItem
import com.example.offlinegallery.domain.model.SyncResult
import com.example.offlinegallery.domain.repository.PhotoRepository
import com.example.offlinegallery.domain.repository.SearchRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Pure diff describing additions, modifications, and deletions between MediaStore and Room. */
internal data class MediaSyncDiff(
    val toInsert: List<MediaStorePhoto>,
    val toUpdate: List<MediaStorePhoto>,
    val toDeleteIds: List<Long>
)

/** Computes which photos are newly added, modified on disk, or removed from MediaStore. */
internal fun computeMediaSyncDiff(
    scanned: List<MediaStorePhoto>,
    existing: List<ExistingPhotoMeta>
): MediaSyncDiff {
    val existingById = existing.associateBy { it.mediaStoreId }
    val scannedIds = HashSet<Long>(scanned.size)

    val toInsert = mutableListOf<MediaStorePhoto>()
    val toUpdate = mutableListOf<MediaStorePhoto>()

    for (photo in scanned) {
        scannedIds.add(photo.mediaStoreId)
        val current = existingById[photo.mediaStoreId]
        if (current == null) {
            toInsert.add(photo)
        } else if (photo.dateModified > current.dateModified || photo.contentUri != current.contentUri) {
            toUpdate.add(photo)
        }
    }

    val toDeleteIds = existing
        .asSequence()
        .map { it.mediaStoreId }
        .filter { it !in scannedIds }
        .toList()

    return MediaSyncDiff(
        toInsert = toInsert,
        toUpdate = toUpdate,
        toDeleteIds = toDeleteIds
    )
}

/** Room + MediaStore backed implementation of [PhotoRepository]. */
@Singleton
class PhotoRepositoryImpl @Inject constructor(
    private val photoDao: PhotoDao,
    private val mediaStoreScanner: MediaStoreScanner,
    private val searchRepository: SearchRepository
) : PhotoRepository {

    override fun observePhotos(): Flow<List<PhotoItem>> =
        photoDao.observeAllPhotos().map { entities ->
            entities.map { it.toDomain() }
        }

    override fun observePhoto(mediaStoreId: Long): Flow<PhotoItem?> =
        photoDao.observePhotoById(mediaStoreId).map { it?.toDomain() }

    override suspend fun updateUserNotes(mediaStoreId: Long, userNotes: String?) {
        withContext(Dispatchers.IO) {
            val normalized = userNotes?.trim()?.takeIf { it.isNotEmpty() }
            photoDao.updateUserNotes(mediaStoreId = mediaStoreId, userNotes = normalized)
        }
    }

    override suspend fun removeDeletedPhotos(mediaStoreIds: List<Long>) {
        if (mediaStoreIds.isEmpty()) return
        withContext(Dispatchers.IO) {
            photoDao.deleteByIds(mediaStoreIds)
            searchRepository.invalidateVectorCache()
        }
    }

    override fun observeIndexingStats(): Flow<IndexingStats> =
        combine(
            photoDao.observeTotalCount(),
            photoDao.observeIndexedCount()
        ) { total, indexed ->
            IndexingStats(totalPhotos = total, indexedPhotos = indexed)
        }

    override suspend fun syncGallery(): SyncResult = withContext(Dispatchers.IO) {
        val scanned = mediaStoreScanner.scanAllImages()
        val existing = photoDao.getExistingPhotoMetadata()
        val diff = computeMediaSyncDiff(scanned = scanned, existing = existing)

        if (diff.toInsert.isNotEmpty() || diff.toUpdate.isNotEmpty() || diff.toDeleteIds.isNotEmpty()) {
            photoDao.applySyncChanges(
                toInsert = diff.toInsert.map { it.toEntity() },
                toUpdate = diff.toUpdate.map { it.toEntity() },
                toDeleteIds = diff.toDeleteIds
            )
        }

        if (diff.toUpdate.isNotEmpty() || diff.toDeleteIds.isNotEmpty()) {
            searchRepository.invalidateVectorCache()
        }

        SyncResult(
            insertedCount = diff.toInsert.size,
            updatedCount = diff.toUpdate.size,
            deletedCount = diff.toDeleteIds.size
        )
    }
}

private fun MediaStorePhoto.toEntity(): PhotoEntity = PhotoEntity(
    mediaStoreId = mediaStoreId,
    contentUri = contentUri,
    dateAdded = dateAdded,
    dateModified = dateModified,
    displayName = displayName,
    bucketName = bucketName,
    sizeBytes = sizeBytes,
    indexStatus = IndexStatus.PENDING
)

private fun PhotoEntity.toDomain(): PhotoItem = PhotoItem(
    mediaStoreId = mediaStoreId,
    contentUri = contentUri,
    dateAdded = dateAdded,
    dateModified = dateModified,
    displayName = displayName,
    bucketName = bucketName,
    sizeBytes = sizeBytes,
    caption = caption,
    userNotes = userNotes,
    indexStatus = indexStatus,
    indexedAt = indexedAt
)
