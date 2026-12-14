package com.example.offlinegallery.data.local.db.entities

import androidx.room.ColumnInfo

/**
 * Projection returned by FTS5 BM25 queries against the `photos_fts` virtual table.
 * Note: `photos_fts` is managed via SQLite FTS5 DDL in [com.example.offlinegallery.data.local.db.AppDatabase]
 * because Room annotations only support FTS3/FTS4.
 */
data class PhotoFtsMatch(
    @ColumnInfo(name = "media_store_id")
    val mediaStoreId: Long,
    @ColumnInfo(name = "bm25_score")
    val bm25Score: Double
)
