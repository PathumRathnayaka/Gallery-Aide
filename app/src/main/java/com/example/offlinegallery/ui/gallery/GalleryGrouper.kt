package com.example.offlinegallery.ui.gallery

import com.example.offlinegallery.domain.model.PhotoItem
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Grouping options for the main gallery grid. */
enum class GalleryGroupingMode {
    BY_DATE,
    BY_FOLDER
}

/** A titled section containing photos in the virtualized gallery grid. */
data class GallerySection(
    val key: String,
    val title: String,
    val photos: List<PhotoItem>
)

/** Groups photos by local calendar date (newest first) or by device folder/bucket name. */
internal fun groupPhotos(
    photos: List<PhotoItem>,
    mode: GalleryGroupingMode,
    zoneId: ZoneId = ZoneId.systemDefault(),
    today: LocalDate = LocalDate.now(zoneId),
    fallbackFolderLabel: String = "Other"
): List<GallerySection> {
    if (photos.isEmpty()) return emptyList()

    return when (mode) {
        GalleryGroupingMode.BY_DATE -> groupByDate(photos, zoneId, today)
        GalleryGroupingMode.BY_FOLDER -> groupByFolder(photos, fallbackFolderLabel)
    }
}

private fun groupByDate(
    photos: List<PhotoItem>,
    zoneId: ZoneId,
    today: LocalDate
): List<GallerySection> {
    val yesterday = today.minusDays(1)
    val sameYearFormatter = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault())
    val fullDateFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault())

    val grouped = LinkedHashMap<LocalDate, MutableList<PhotoItem>>()
    for (photo in photos) {
        val date = Instant.ofEpochSecond(photo.dateAdded.coerceAtLeast(0L))
            .atZone(zoneId)
            .toLocalDate()
        grouped.getOrPut(date) { mutableListOf() }.add(photo)
    }

    return grouped.entries.map { (date, items) ->
        val title = when {
            date == today -> "Today"
            date == yesterday -> "Yesterday"
            date.year == today.year -> date.format(sameYearFormatter)
            else -> date.format(fullDateFormatter)
        }
        GallerySection(
            key = "date_$date",
            title = title,
            photos = items
        )
    }
}

private fun groupByFolder(
    photos: List<PhotoItem>,
    fallbackFolderLabel: String
): List<GallerySection> {
    val grouped = photos.groupBy { photo ->
        photo.bucketName?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackFolderLabel
    }

    return grouped.entries
        .sortedByDescending { (_, items) -> items.maxOfOrNull { it.dateAdded } ?: 0L }
        .map { (folder, items) ->
            GallerySection(
                key = "folder_$folder",
                title = "$folder (${items.size})",
                photos = items
            )
        }
}
