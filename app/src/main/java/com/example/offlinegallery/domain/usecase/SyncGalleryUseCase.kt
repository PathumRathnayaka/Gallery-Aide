package com.example.offlinegallery.domain.usecase

import com.example.offlinegallery.domain.model.SyncResult
import com.example.offlinegallery.domain.repository.PhotoRepository
import javax.inject.Inject

/** Synchronizes the local Room database with photos currently present in Android MediaStore. */
class SyncGalleryUseCase @Inject constructor(
    private val photoRepository: PhotoRepository
) {
    suspend operator fun invoke(): SyncResult = photoRepository.syncGallery()
}
