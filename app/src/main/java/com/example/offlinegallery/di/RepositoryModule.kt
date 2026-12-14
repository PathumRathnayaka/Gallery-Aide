package com.example.offlinegallery.di

import com.example.offlinegallery.data.repository.PhotoRepositoryImpl
import com.example.offlinegallery.data.repository.SearchRepositoryImpl
import com.example.offlinegallery.domain.repository.PhotoRepository
import com.example.offlinegallery.domain.repository.SearchRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Hilt bindings connecting domain repository interfaces to data implementations. */
@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindPhotoRepository(impl: PhotoRepositoryImpl): PhotoRepository

    @Binds
    @Singleton
    abstract fun bindSearchRepository(impl: SearchRepositoryImpl): SearchRepository
}
