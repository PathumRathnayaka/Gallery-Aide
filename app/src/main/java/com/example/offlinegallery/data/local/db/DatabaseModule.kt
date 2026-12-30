package com.example.offlinegallery.data.local.db

import android.content.Context
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import javax.inject.Singleton

/** Hilt module providing the Room database singleton backed by BundledSQLiteDriver (FTS5 enabled). */
@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            AppDatabase.DATABASE_NAME
        )
            .setDriver(BundledSQLiteDriver())
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .setQueryCoroutineContext(Dispatchers.IO)
            .addCallback(AppDatabase.FTS5_CALLBACK)
            .build()

    @Provides
    fun providePhotoDao(database: AppDatabase): PhotoDao = database.photoDao()
}
