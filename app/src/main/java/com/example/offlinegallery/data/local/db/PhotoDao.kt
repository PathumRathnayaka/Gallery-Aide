package com.example.offlinegallery.data.local.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.RoomRawQuery
import androidx.room.Transaction
import com.example.offlinegallery.data.local.db.entities.PhotoEntity
import com.example.offlinegallery.data.local.db.entities.PhotoFtsMatch
import com.example.offlinegallery.domain.model.IndexStatus
import kotlinx.coroutines.flow.Flow

/** Lightweight projection used during MediaStore diffing to avoid reading embedding BLOBs. */
data class ExistingPhotoMeta(
    @ColumnInfo(name = "media_store_id") val mediaStoreId: Long,
    @ColumnInfo(name = "date_modified") val dateModified: Long,
    @ColumnInfo(name = "content_uri") val contentUri: String
)

/** Lightweight projection loading only ID + embedding BLOB for fast in-memory vector caching. */
data class PhotoEmbeddingRow(
    @ColumnInfo(name = "media_store_id") val mediaStoreId: Long,
    @ColumnInfo(name = "embedding") val embedding: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PhotoEmbeddingRow) return false
        return mediaStoreId == other.mediaStoreId && embedding.contentEquals(other.embedding)
    }

    override fun hashCode(): Int = 31 * mediaStoreId.hashCode() + embedding.contentHashCode()
}

/** Logical payload sizes in bytes, excluding SQLite page and index overhead. */
data class IndexPayloadSize(
    @ColumnInfo(name = "caption_bytes") val captionBytes: Long,
    @ColumnInfo(name = "embedding_bytes") val embeddingBytes: Long,
    @ColumnInfo(name = "ocr_bytes") val ocrBytes: Long,
    @ColumnInfo(name = "indexed_count") val indexedCount: Long
)

/** Room DAO for photo metadata, indexing queue state, and FTS5 lexical search. */
@Dao
interface PhotoDao {
    @Query("""
        SELECT * FROM photos WHERE ocr_status = 0
        ORDER BY CASE WHEN
            lower(coalesce(bucket_name, '') || ' ' || coalesce(display_name, '')) LIKE '%screenshot%' OR
            lower(coalesce(bucket_name, '') || ' ' || coalesce(display_name, '')) LIKE '%screen shot%' OR
            lower(coalesce(bucket_name, '') || ' ' || coalesce(display_name, '')) LIKE '%whatsapp%' OR
            lower(coalesce(bucket_name, '') || ' ' || coalesce(display_name, '')) LIKE '%document%' OR
            lower(coalesce(bucket_name, '') || ' ' || coalesce(display_name, '')) LIKE '%scan%' OR
            lower(coalesce(bucket_name, '') || ' ' || coalesce(display_name, '')) LIKE '%receipt%' OR
            lower(coalesce(bucket_name, '') || ' ' || coalesce(display_name, '')) LIKE '%telegram%'
            THEN 0 ELSE 1 END, date_added DESC
        LIMIT :limit
    """)
    suspend fun getOcrBatch(limit: Int): List<PhotoEntity>

    @Query("""
        UPDATE photos SET ocr_text = :text, ocr_normalized = :normalized,
            ocr_status = 1, ocr_attempts = 0,
            index_status = CASE WHEN index_status = :indexedStatus AND :text IS NOT NULL
                THEN :pendingStatus ELSE index_status END
        WHERE media_store_id = :id
    """)
    suspend fun saveOcr(id: Long, text: String?, normalized: String?,
        indexedStatus: IndexStatus = IndexStatus.INDEXED, pendingStatus: IndexStatus = IndexStatus.PENDING)

    @Query("""
        UPDATE photos SET ocr_attempts = ocr_attempts + 1,
            ocr_status = CASE WHEN ocr_attempts + 1 >= 3 THEN 2 ELSE 0 END
        WHERE media_store_id = :id
    """)
    suspend fun recordOcrFailure(id: Long)

    @RawQuery
    suspend fun findExactOcrMatchesRaw(query: RoomRawQuery): List<Long>

    suspend fun findExactOcrMatches(normalized: String, limit: Int): List<Long> {
        if (normalized.isBlank()) return emptyList()
        return findExactOcrMatchesRaw(RoomRawQuery(
            sql = """
                SELECT p.media_store_id FROM photos_fts
                JOIN photos p ON p.media_store_id = photos_fts.media_store_id
                WHERE photos_fts MATCH ? AND instr(' ' || p.ocr_normalized || ' ', ' ' || ? || ' ') > 0
                ORDER BY bm25(photos_fts), p.date_added DESC LIMIT ?
            """.trimIndent(),
            onBindStatement = { stmt ->
                stmt.bindText(1, "\"" + normalized + "\"")
                stmt.bindText(2, normalized)
                stmt.bindInt(3, limit)
            }
        ))
    }
    @Query("""
        SELECT COALESCE(SUM(length(CAST(caption AS BLOB))), 0) AS caption_bytes,
               COALESCE(SUM(length(embedding)), 0) AS embedding_bytes,
               COALESCE(SUM(length(CAST(ocr_text AS BLOB))), 0) AS ocr_bytes,
               COUNT(CASE WHEN index_status = :indexedStatus THEN 1 END) AS indexed_count
        FROM photos
    """)
    suspend fun getIndexPayloadSize(indexedStatus: IndexStatus = IndexStatus.INDEXED): IndexPayloadSize

    @Query("""
        SELECT media_store_id, content_uri, date_added, date_modified, display_name, bucket_name,
            size_bytes, caption, user_notes, NULL AS embedding, index_status, retry_count, indexed_at,
            NULL AS ocr_text, NULL AS ocr_normalized, ocr_status, ocr_attempts
        FROM photos ORDER BY date_added DESC
    """)
    fun observeAllPhotos(): Flow<List<PhotoEntity>>

    @Query("SELECT * FROM photos WHERE media_store_id = :mediaStoreId")
    fun observePhotoById(mediaStoreId: Long): Flow<PhotoEntity?>

    @Query("SELECT * FROM photos WHERE media_store_id = :mediaStoreId")
    suspend fun getPhotoByIdOnce(mediaStoreId: Long): PhotoEntity?

    @Query("UPDATE photos SET user_notes = :userNotes WHERE media_store_id = :mediaStoreId")
    suspend fun updateUserNotes(mediaStoreId: Long, userNotes: String?)

    @Query("UPDATE photos SET embedding = :embedding, indexed_at = :indexedAt WHERE media_store_id = :mediaStoreId")
    suspend fun updateEmbedding(mediaStoreId: Long, embedding: ByteArray, indexedAt: Long)

    @Query("UPDATE photos SET index_status = :pendingStatus WHERE index_status = :processingStatus")
    suspend fun resetStuckProcessingToPending(
        pendingStatus: IndexStatus = IndexStatus.PENDING,
        processingStatus: IndexStatus = IndexStatus.PROCESSING
    )

    @Query(
        """
        SELECT * FROM photos
        WHERE index_status = :pendingStatus
           OR (index_status = :failedStatus AND retry_count < :maxRetries)
        ORDER BY date_added DESC
        LIMIT :limit
        """
    )
    suspend fun getNextPendingBatch(
        limit: Int = 10,
        pendingStatus: IndexStatus = IndexStatus.PENDING,
        failedStatus: IndexStatus = IndexStatus.FAILED,
        maxRetries: Int = 3
    ): List<PhotoEntity>

    @Query("UPDATE photos SET index_status = :processingStatus WHERE media_store_id IN (:ids)")
    suspend fun markPhotosProcessingChunk(
        ids: List<Long>,
        processingStatus: IndexStatus = IndexStatus.PROCESSING
    )

    @Transaction
    suspend fun markPhotosProcessing(ids: List<Long>) {
        ids.chunked(SQLITE_MAX_BIND_PARAMS).forEach { chunk ->
            markPhotosProcessingChunk(chunk)
        }
    }

    @Query(
        """
        UPDATE photos
        SET caption = :caption,
            embedding = :embedding,
            index_status = :indexedStatus,
            retry_count = 0,
            indexed_at = :indexedAt
        WHERE media_store_id = :mediaStoreId
        """
    )
    suspend fun saveIndexedPhoto(
        mediaStoreId: Long,
        caption: String,
        embedding: ByteArray,
        indexedAt: Long,
        indexedStatus: IndexStatus = IndexStatus.INDEXED
    )

    @Query(
        """
        UPDATE photos
        SET index_status = :failedStatus,
            retry_count = retry_count + 1
        WHERE media_store_id = :mediaStoreId
        """
    )
    suspend fun markPhotoFailed(
        mediaStoreId: Long,
        failedStatus: IndexStatus = IndexStatus.FAILED
    )

    @Query("SELECT media_store_id, embedding FROM photos WHERE embedding IS NOT NULL")
    suspend fun getAllEmbeddings(): List<PhotoEmbeddingRow>

    @Query("SELECT * FROM photos WHERE media_store_id IN (:ids)")
    suspend fun getPhotosByIdsChunk(ids: List<Long>): List<PhotoEntity>

    @Transaction
    suspend fun getPhotosByIds(ids: List<Long>): List<PhotoEntity> {
        if (ids.isEmpty()) return emptyList()
        val result = ArrayList<PhotoEntity>(ids.size)
        ids.chunked(SQLITE_MAX_BIND_PARAMS).forEach { chunk ->
            result.addAll(getPhotosByIdsChunk(chunk))
        }
        return result
    }

    @Query("SELECT COUNT(*) FROM photos")
    fun observeTotalCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM photos WHERE index_status = :indexedStatus")
    fun observeIndexedCount(indexedStatus: IndexStatus = IndexStatus.INDEXED): Flow<Int>

    @Query("SELECT media_store_id, date_modified, content_uri FROM photos")
    suspend fun getExistingPhotoMetadata(): List<ExistingPhotoMeta>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(photos: List<PhotoEntity>)

    @Query(
        """
        UPDATE photos
        SET content_uri = :contentUri,
            date_added = :dateAdded,
            date_modified = :dateModified,
            display_name = :displayName,
            bucket_name = :bucketName,
            size_bytes = :sizeBytes,
            caption = NULL,
            embedding = NULL,
            indexed_at = NULL,
            ocr_text = NULL,
            ocr_normalized = NULL,
            ocr_status = 0,
            ocr_attempts = 0,
            index_status = :pendingStatus,
            retry_count = 0
        WHERE media_store_id = :mediaStoreId
        """
    )
    suspend fun markModifiedPhotoPending(
        mediaStoreId: Long,
        contentUri: String,
        dateAdded: Long,
        dateModified: Long,
        displayName: String?,
        bucketName: String?,
        sizeBytes: Long,
        pendingStatus: IndexStatus = IndexStatus.PENDING
    )

    @Query("DELETE FROM photos WHERE media_store_id IN (:ids)")
    suspend fun deleteByIdsChunk(ids: List<Long>)

    /** Deletes photos in chunks to stay well below SQLite's bind-parameter limit. */
    @Transaction
    suspend fun deleteByIds(ids: List<Long>) {
        ids.chunked(SQLITE_MAX_BIND_PARAMS).forEach { chunk ->
            deleteByIdsChunk(chunk)
        }
    }

    /** Atomically applies MediaStore additions, modifications, and deletions via Room driver transactions. */
    @Transaction
    suspend fun applySyncChanges(
        toInsert: List<PhotoEntity>,
        toUpdate: List<PhotoEntity>,
        toDeleteIds: List<Long>
    ) {
        if (toInsert.isNotEmpty()) {
            toInsert.chunked(SQLITE_MAX_BIND_PARAMS).forEach { chunk ->
                insertIgnore(chunk)
            }
        }
        for (modified in toUpdate) {
            markModifiedPhotoPending(
                mediaStoreId = modified.mediaStoreId,
                contentUri = modified.contentUri,
                dateAdded = modified.dateAdded,
                dateModified = modified.dateModified,
                displayName = modified.displayName,
                bucketName = modified.bucketName,
                sizeBytes = modified.sizeBytes
            )
        }
        if (toDeleteIds.isNotEmpty()) {
            deleteByIds(toDeleteIds)
        }
    }

    @RawQuery
    suspend fun searchFtsRaw(query: RoomRawQuery): List<PhotoFtsMatch>

    /** Queries `photos_fts` using BM25 ranking (lower raw bm25 value = better match). */
    suspend fun searchFts(ftsMatchExpression: String, limit: Int = 200): List<PhotoFtsMatch> {
        if (ftsMatchExpression.isBlank()) return emptyList()
        val rawQuery = RoomRawQuery(
            sql = """
                SELECT media_store_id, bm25(photos_fts) AS bm25_score
                FROM photos_fts
                WHERE photos_fts MATCH ?
                ORDER BY bm25_score ASC
                LIMIT ?
            """.trimIndent(),
            onBindStatement = { stmt ->
                stmt.bindText(1, ftsMatchExpression)
                stmt.bindInt(2, limit)
            }
        )
        return searchFtsRaw(rawQuery)
    }

    private companion object {
        const val SQLITE_MAX_BIND_PARAMS = 500
    }
}
