package com.example.offlinegallery.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import com.example.offlinegallery.data.local.db.entities.PhotoEntity

/**
 * Primary Room database storing photo metadata, embedding BLOBs, and the SQLite FTS5
 * virtual table (`photos_fts`) powered by [androidx.sqlite.driver.bundled.BundledSQLiteDriver].
 */
@Database(
    entities = [PhotoEntity::class],
    version = 1,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun photoDao(): PhotoDao

    companion object {
        const val DATABASE_NAME = "offline_gallery.db"

        /** Ensures `photos_fts` and its sync triggers exist whenever the DB is created or opened. */
        val FTS5_CALLBACK = object : Callback() {
            override fun onCreate(connection: SQLiteConnection) {
                super.onCreate(connection)
                ensureFts5Schema(connection)
            }

            override fun onOpen(connection: SQLiteConnection) {
                super.onOpen(connection)
                ensureFts5Schema(connection)
            }
        }

        internal fun ensureFts5Schema(connection: SQLiteConnection) {
            connection.execSQL(
                """
                CREATE VIRTUAL TABLE IF NOT EXISTS photos_fts USING fts5(
                    media_store_id UNINDEXED,
                    searchable_text,
                    tokenize = 'porter unicode61'
                )
                """.trimIndent()
            )
            connection.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS photos_ai_fts
                AFTER INSERT ON photos
                WHEN trim(coalesce(new.caption, '') || ' ' || coalesce(new.user_notes, '')) != ''
                BEGIN
                    INSERT INTO photos_fts(media_store_id, searchable_text)
                    VALUES (
                        new.media_store_id,
                        trim(coalesce(new.caption, '') || ' ' || coalesce(new.user_notes, ''))
                    );
                END
                """.trimIndent()
            )
            connection.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS photos_au_fts
                AFTER UPDATE OF caption, user_notes ON photos
                BEGIN
                    DELETE FROM photos_fts WHERE media_store_id = old.media_store_id;
                    INSERT INTO photos_fts(media_store_id, searchable_text)
                    SELECT
                        new.media_store_id,
                        trim(coalesce(new.caption, '') || ' ' || coalesce(new.user_notes, ''))
                    WHERE trim(coalesce(new.caption, '') || ' ' || coalesce(new.user_notes, '')) != '';
                END
                """.trimIndent()
            )
            connection.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS photos_ad_fts
                AFTER DELETE ON photos
                BEGIN
                    DELETE FROM photos_fts WHERE media_store_id = old.media_store_id;
                END
                """.trimIndent()
            )
        }
    }
}
