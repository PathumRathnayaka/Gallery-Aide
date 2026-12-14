package com.example.offlinegallery.ui.gallery

import com.example.offlinegallery.domain.model.IndexStatus
import com.example.offlinegallery.domain.model.PhotoItem
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class GalleryGrouperTest {

    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 12)

    @Test
    fun `groupPhotos BY_DATE labels Today, Yesterday, and older dates`() {
        val todaySec = today.atStartOfDay(zone).toEpochSecond() + 3600
        val yesterdaySec = today.minusDays(1).atStartOfDay(zone).toEpochSecond() + 3600
        val lastYearSec = LocalDate.of(2025, 5, 10).atStartOfDay(zone).toEpochSecond()

        val photos = listOf(
            samplePhoto(1L, todaySec, "Camera"),
            samplePhoto(2L, yesterdaySec, "Camera"),
            samplePhoto(3L, lastYearSec, "Downloads")
        )

        val sections = groupPhotos(
            photos = photos,
            mode = GalleryGroupingMode.BY_DATE,
            zoneId = zone,
            today = today
        )

        assertEquals(3, sections.size)
        assertEquals("Today", sections[0].title)
        assertEquals("Yesterday", sections[1].title)
        assertEquals(listOf(1L), sections[0].photos.map { it.mediaStoreId })
        assertEquals(listOf(2L), sections[1].photos.map { it.mediaStoreId })
        assertEquals(listOf(3L), sections[2].photos.map { it.mediaStoreId })
    }

    @Test
    fun `groupPhotos BY_FOLDER groups by bucket name and orders by newest photo`() {
        val photos = listOf(
            samplePhoto(1L, 100L, "Screenshots"),
            samplePhoto(2L, 300L, "Camera"),
            samplePhoto(3L, 250L, "Camera"),
            samplePhoto(4L, 50L, null)
        )

        val sections = groupPhotos(
            photos = photos,
            mode = GalleryGroupingMode.BY_FOLDER,
            zoneId = zone,
            today = today,
            fallbackFolderLabel = "Other"
        )

        assertEquals(listOf("Camera (2)", "Screenshots (1)", "Other (1)"), sections.map { it.title })
        assertEquals(listOf(2L, 3L), sections[0].photos.map { it.mediaStoreId })
    }

    private fun samplePhoto(id: Long, dateAdded: Long, bucket: String?): PhotoItem = PhotoItem(
        mediaStoreId = id,
        contentUri = "content://media/$id",
        dateAdded = dateAdded,
        dateModified = dateAdded,
        displayName = "img_$id.jpg",
        bucketName = bucket,
        sizeBytes = 1024L,
        caption = null,
        userNotes = null,
        indexStatus = IndexStatus.PENDING,
        indexedAt = null
    )
}
