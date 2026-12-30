package com.example.offlinegallery.data.local.db.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.offlinegallery.domain.model.IndexStatus

/**
 * Core Room entity representing a MediaStore photo, its indexing state,
 * generated/user captions, and 384-dim L2-normalized embedding vector BLOB.
 */
@Entity(
    tableName = "photos",
    indices = [
        Index(value = ["index_status"], name = "idx_photos_status"),
        Index(value = ["ocr_status"], name = "idx_photos_ocr_status"),
        Index(value = ["date_added"], orders = [Index.Order.DESC], name = "idx_photos_date")
    ]
)
data class PhotoEntity(
    @PrimaryKey
    @ColumnInfo(name = "media_store_id")
    val mediaStoreId: Long,

    @ColumnInfo(name = "content_uri")
    val contentUri: String,

    @ColumnInfo(name = "date_added")
    val dateAdded: Long,

    @ColumnInfo(name = "date_modified")
    val dateModified: Long,

    @ColumnInfo(name = "display_name")
    val displayName: String? = null,

    @ColumnInfo(name = "bucket_name")
    val bucketName: String? = null,

    @ColumnInfo(name = "size_bytes")
    val sizeBytes: Long = 0L,

    @ColumnInfo(name = "caption")
    val caption: String? = null,

    @ColumnInfo(name = "user_notes")
    val userNotes: String? = null,

    @ColumnInfo(name = "embedding", typeAffinity = ColumnInfo.BLOB)
    val embedding: ByteArray? = null,

    @ColumnInfo(name = "index_status")
    val indexStatus: IndexStatus = IndexStatus.PENDING,

    @ColumnInfo(name = "retry_count")
    val retryCount: Int = 0,

    @ColumnInfo(name = "indexed_at")
    val indexedAt: Long? = null,
    @ColumnInfo(name = "ocr_text") val ocrText: String? = null,
    @ColumnInfo(name = "ocr_normalized") val ocrNormalized: String? = null,
    @ColumnInfo(name = "ocr_status", defaultValue = "0") val ocrStatus: Int = 0,
    @ColumnInfo(name = "ocr_attempts", defaultValue = "0") val ocrAttempts: Int = 0
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PhotoEntity) return false
        return mediaStoreId == other.mediaStoreId &&
            contentUri == other.contentUri &&
            dateAdded == other.dateAdded &&
            dateModified == other.dateModified &&
            displayName == other.displayName &&
            bucketName == other.bucketName &&
            sizeBytes == other.sizeBytes &&
            caption == other.caption &&
            userNotes == other.userNotes &&
            embedding.contentEquals(other.embedding) &&
            indexStatus == other.indexStatus &&
            retryCount == other.retryCount &&
            indexedAt == other.indexedAt &&
            ocrText == other.ocrText && ocrNormalized == other.ocrNormalized &&
            ocrStatus == other.ocrStatus && ocrAttempts == other.ocrAttempts
    }

    override fun hashCode(): Int {
        var result = mediaStoreId.hashCode()
        result = 31 * result + contentUri.hashCode()
        result = 31 * result + dateAdded.hashCode()
        result = 31 * result + dateModified.hashCode()
        result = 31 * result + (displayName?.hashCode() ?: 0)
        result = 31 * result + (bucketName?.hashCode() ?: 0)
        result = 31 * result + sizeBytes.hashCode()
        result = 31 * result + (caption?.hashCode() ?: 0)
        result = 31 * result + (userNotes?.hashCode() ?: 0)
        result = 31 * result + (embedding?.contentHashCode() ?: 0)
        result = 31 * result + indexStatus.hashCode()
        result = 31 * result + retryCount
        result = 31 * result + (indexedAt?.hashCode() ?: 0)
        result = 31 * result + (ocrText?.hashCode() ?: 0)
        result = 31 * result + (ocrNormalized?.hashCode() ?: 0)
        result = 31 * result + ocrStatus
        result = 31 * result + ocrAttempts
        return result
    }
}
