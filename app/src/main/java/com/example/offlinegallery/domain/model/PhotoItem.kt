package com.example.offlinegallery.domain.model

/** Domain representation of a gallery photo exposed to the UI and use cases. */
data class PhotoItem(
    val mediaStoreId: Long,
    val contentUri: String,
    val dateAdded: Long,
    val dateModified: Long,
    val displayName: String?,
    val bucketName: String?,
    val sizeBytes: Long,
    val caption: String?,
    val userNotes: String?,
    val indexStatus: IndexStatus,
    val indexedAt: Long?,
    val ocrText: String? = null
)

/** Summary counts for the gallery indexing progress banner. */
data class IndexingStats(
    val totalPhotos: Int = 0,
    val indexedPhotos: Int = 0
)

/** Outcome counts produced by a MediaStore synchronization pass. */
data class SyncResult(
    val insertedCount: Int,
    val updatedCount: Int,
    val deletedCount: Int
)
