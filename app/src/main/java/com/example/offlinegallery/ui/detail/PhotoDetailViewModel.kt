package com.example.offlinegallery.ui.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.offlinegallery.domain.model.PhotoItem
import com.example.offlinegallery.domain.repository.PhotoRepository
import com.example.offlinegallery.domain.usecase.UpdateUserNotesUseCase
import com.example.offlinegallery.worker.PhotoIndexingScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** ViewModel backing the full-screen photo viewer and custom caption/notes editor. */
@HiltViewModel
class PhotoDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val photoRepository: PhotoRepository,
    private val updateUserNotesUseCase: UpdateUserNotesUseCase,
    private val indexingScheduler: PhotoIndexingScheduler
) : ViewModel() {

    val initialPhotoId: Long = checkNotNull(savedStateHandle["mediaStoreId"])

    val photos: StateFlow<List<PhotoItem>> = photoRepository.observePhotos()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    /** Saves user-supplied notes/tags to Room and refreshes FTS5 + embedding vectors. */
    fun saveUserNotes(mediaStoreId: Long, notes: String) {
        viewModelScope.launch {
            updateUserNotesUseCase(mediaStoreId = mediaStoreId, notes = notes)
        }
    }

    /** Removes a photo deleted via MediaStore from Room and invalidates the vector cache. */
    fun onPhotoDeleted(deletedIds: List<Long>) {
        if (deletedIds.isEmpty()) return
        viewModelScope.launch {
            photoRepository.removeDeletedPhotos(deletedIds)
        }
    }

    fun onCroppedPhotoSaved() {
        viewModelScope.launch {
            photoRepository.syncGallery()
            indexingScheduler.scheduleIfReady()
        }
    }
}
