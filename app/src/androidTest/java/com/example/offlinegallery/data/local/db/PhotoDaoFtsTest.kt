package com.example.offlinegallery.data.local.db

import android.content.Context
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.offlinegallery.data.local.db.entities.PhotoEntity
import com.example.offlinegallery.domain.model.IndexStatus
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Verifies Room + FTS5 virtual table triggers and BM25 search on Android SQLite. */
@RunWith(AndroidJUnit4::class)
class PhotoDaoFtsTest {

    private lateinit var database: AppDatabase
    private lateinit var photoDao: PhotoDao

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .setDriver(BundledSQLiteDriver())
            .addCallback(AppDatabase.FTS5_CALLBACK)
            .build()
        photoDao = database.photoDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun ocrUpdatesAreSearchableAsExactPhrases() = runBlocking {
        photoDao.insertIgnore(listOf(PhotoEntity(
            mediaStoreId = 30L, contentUri = "content://media/30", dateAdded = 300L, dateModified = 300L
        )))
        photoDao.saveOcr(30L, "Invoice 123 paid", "invoice 123 paid")
        assertEquals(listOf(30L), photoDao.findExactOcrMatches("invoice 123", 10))
        assertEquals(emptyList<Long>(), photoDao.findExactOcrMatches("invoice 12", 10))
        assertEquals(listOf(30L), photoDao.searchFts("paid").map { it.mediaStoreId })
    }

    @Test
    fun insertingAndDeletingPhotosKeepsFts5Synced() = runBlocking {
        photoDao.insertIgnore(
            listOf(
                PhotoEntity(
                    mediaStoreId = 10L,
                    contentUri = "content://media/10",
                    dateAdded = 100L,
                    dateModified = 100L,
                    caption = "One man holding a black camera near a motorcycle outdoors.",
                    indexStatus = IndexStatus.INDEXED
                ),
                PhotoEntity(
                    mediaStoreId = 20L,
                    contentUri = "content://media/20",
                    dateAdded = 200L,
                    dateModified = 200L,
                    caption = "Two dogs running on a sandy beach.",
                    indexStatus = IndexStatus.INDEXED
                )
            )
        )

        val matches = photoDao.searchFts("motorcycle")
        assertEquals(listOf(10L), matches.map { it.mediaStoreId })

        photoDao.deleteByIds(listOf(10L))
        val afterDelete = photoDao.searchFts("motorcycle")
        assertEquals(emptyList<Long>(), afterDelete.map { it.mediaStoreId })

        photoDao.updateUserNotes(20L, "Golden retriever near ocean")
        val afterNoteUpdate = photoDao.searchFts("retriever")
        assertEquals(listOf(20L), afterNoteUpdate.map { it.mediaStoreId })
    }
}
