package com.example.offlinegallery.data.local.mediastore

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Raw photo record read directly from Android's MediaStore. */
data class MediaStorePhoto(
    val mediaStoreId: Long,
    val contentUri: String,
    val dateAdded: Long,
    val dateModified: Long,
    val displayName: String?,
    val bucketName: String?,
    val sizeBytes: Long
)

/** Queries device images from [MediaStore.Images.Media.EXTERNAL_CONTENT_URI]. */
@Singleton
class MediaStoreScanner @Inject constructor(
    @ApplicationContext private val context: Context
) {
    /** Reads all non-empty images ordered newest-first by date added. */
    suspend fun scanAllImages(): List<MediaStorePhoto> = withContext(Dispatchers.IO) {
        val resolver: ContentResolver = context.contentResolver
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI

        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.DATE_MODIFIED,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Images.Media.SIZE
        )

        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.Images.Media.SIZE} > 0 AND ${MediaStore.Images.Media.IS_PENDING} = 0"
        } else {
            "${MediaStore.Images.Media.SIZE} > 0"
        }

        val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"
        val results = mutableListOf<MediaStorePhoto>()

        resolver.query(collection, projection, selection, null, sortOrder)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val addedCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
            val modifiedCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val bucketCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val uri = ContentUris.withAppendedId(collection, id).toString()
                results.add(
                    MediaStorePhoto(
                        mediaStoreId = id,
                        contentUri = uri,
                        dateAdded = cursor.getLong(addedCol),
                        dateModified = cursor.getLong(modifiedCol),
                        displayName = cursor.getString(nameCol),
                        bucketName = cursor.getString(bucketCol),
                        sizeBytes = cursor.getLong(sizeCol)
                    )
                )
            }
        }
        results
    }
}
