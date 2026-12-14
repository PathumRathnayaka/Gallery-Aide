package com.example.offlinegallery.data.repository

import com.example.offlinegallery.data.local.db.ExistingPhotoMeta
import com.example.offlinegallery.data.local.mediastore.MediaStorePhoto
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaSyncDiffTest {

    @Test
    fun `computeMediaSyncDiff detects inserts, updates, unchanged, and deletions`() {
        val scanned = listOf(
            // Unchanged
            MediaStorePhoto(
                mediaStoreId = 1L,
                contentUri = "content://media/external/images/media/1",
                dateAdded = 100L,
                dateModified = 200L,
                displayName = "unchanged.jpg",
                bucketName = "Camera",
                sizeBytes = 1024L
            ),
            // Modified timestamp
            MediaStorePhoto(
                mediaStoreId = 2L,
                contentUri = "content://media/external/images/media/2",
                dateAdded = 110L,
                dateModified = 350L,
                displayName = "edited.jpg",
                bucketName = "Camera",
                sizeBytes = 2048L
            ),
            // Brand new photo
            MediaStorePhoto(
                mediaStoreId = 3L,
                contentUri = "content://media/external/images/media/3",
                dateAdded = 400L,
                dateModified = 400L,
                displayName = "new.jpg",
                bucketName = "Downloads",
                sizeBytes = 4096L
            )
        )

        val existing = listOf(
            ExistingPhotoMeta(
                mediaStoreId = 1L,
                dateModified = 200L,
                contentUri = "content://media/external/images/media/1"
            ),
            ExistingPhotoMeta(
                mediaStoreId = 2L,
                dateModified = 300L,
                contentUri = "content://media/external/images/media/2"
            ),
            ExistingPhotoMeta(
                mediaStoreId = 99L,
                dateModified = 50L,
                contentUri = "content://media/external/images/media/99"
            )
        )

        val diff = computeMediaSyncDiff(scanned = scanned, existing = existing)

        assertEquals(listOf(3L), diff.toInsert.map { it.mediaStoreId })
        assertEquals(listOf(2L), diff.toUpdate.map { it.mediaStoreId })
        assertEquals(listOf(99L), diff.toDeleteIds)
    }
}
