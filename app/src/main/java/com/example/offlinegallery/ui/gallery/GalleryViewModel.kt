package com.example.offlinegallery.ui.gallery

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.offlinegallery.data.local.mediastore.MediaStoreObserver
import com.example.offlinegallery.data.preferences.UserPreferencesRepository
import com.example.offlinegallery.domain.model.IndexingStats
import com.example.offlinegallery.domain.repository.PhotoRepository
import com.example.offlinegallery.domain.usecase.SyncGalleryUseCase
import com.example.offlinegallery.worker.PhotoIndexingScheduler
import com.example.offlinegallery.worker.IndexingWorkSnapshot
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** UI state backing the main photo gallery screen. */
data class GalleryUiState(
    val sections: List<GallerySection> = emptyList(),
    val totalCount: Int = 0,
    val selectedPhotoIds: Set<Long> = emptySet(),
    val groupingMode: GalleryGroupingMode = GalleryGroupingMode.BY_DATE,
    val indexingStats: IndexingStats = IndexingStats(),
    val indexingPaused: Boolean = false,
    val indexingWork: IndexingWorkSnapshot = IndexingWorkSnapshot(),
    val requireChargingForIndexing: Boolean = false,
    val isSyncing: Boolean = false,
    val errorMessage: String? = null
) {
    val isSelectionMode: Boolean
        get() = selectedPhotoIds.isNotEmpty()
}

/** ViewModel managing MediaStore observation, sync, indexing controls, and reactive gallery sections. */
@HiltViewModel
class GalleryViewModel @Inject constructor(
    private val photoRepository: PhotoRepository,
    preferencesRepository: UserPreferencesRepository,
    private val syncGalleryUseCase: SyncGalleryUseCase,
    private val mediaStoreObserver: MediaStoreObserver,
    private val indexingScheduler: PhotoIndexingScheduler
) : ViewModel() {

    private val groupingMode = MutableStateFlow(GalleryGroupingMode.BY_DATE)
    private val selectedIds = MutableStateFlow<Set<Long>>(emptySet())
    private val isSyncing = MutableStateFlow(false)
    private val errorMessage = MutableStateFlow<String?>(null)
    private var observerJob: Job? = null

    val uiState: StateFlow<GalleryUiState> = combine(
        photoRepository.observePhotos(),
        groupingMode,
        selectedIds,
        photoRepository.observeIndexingStats(),
        preferencesRepository.preferences,
        indexingScheduler.observeIndexingWork(),
        isSyncing,
        errorMessage
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val photos = values[0] as List<com.example.offlinegallery.domain.model.PhotoItem>
        val mode = values[1] as GalleryGroupingMode
        @Suppress("UNCHECKED_CAST")
        val selected = values[2] as Set<Long>
        val stats = values[3] as IndexingStats
        val prefs = values[4] as com.example.offlinegallery.data.preferences.UserPreferences
        val work = values[5] as IndexingWorkSnapshot
        val syncing = values[6] as Boolean
        val error = values[7] as String?

        GalleryUiState(
            sections = groupPhotos(photos = photos, mode = mode),
            totalCount = photos.size,
            selectedPhotoIds = selected,
            groupingMode = mode,
            indexingStats = stats,
            indexingPaused = prefs.indexingPaused,
            indexingWork = work,
            requireChargingForIndexing = prefs.requireChargingForIndexing,
            isSyncing = syncing,
            errorMessage = error
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = GalleryUiState()
    )

    /** Begins observing MediaStore updates and runs an initial gallery sync. */
    fun onPermissionGranted() {
        if (observerJob == null) {
            observerJob = viewModelScope.launch {
                mediaStoreObserver.observeChanges().collect {
                    syncGallery()
                }
            }
        }
        syncGallery()
    }

    /** Switches between date-grouped and folder-grouped views. */
    fun setGroupingMode(mode: GalleryGroupingMode) {
        groupingMode.value = mode
    }

    fun togglePhotoSelection(mediaStoreId: Long) {
        val current = selectedIds.value
        selectedIds.value = if (mediaStoreId in current) {
            current - mediaStoreId
        } else {
            current + mediaStoreId
        }
    }

    fun selectAllVisible() {
        val allIds = uiState.value.sections.asSequence()
            .flatMap { it.photos.asSequence() }
            .map { it.mediaStoreId }
            .toSet()
        selectedIds.value = allIds
    }

    fun clearSelection() {
        selectedIds.value = emptySet()
    }

    fun onPhotosDeleted(mediaStoreIds: List<Long>) {
        if (mediaStoreIds.isEmpty()) return
        selectedIds.value = selectedIds.value - mediaStoreIds.toSet()
        viewModelScope.launch {
            photoRepository.removeDeletedPhotos(mediaStoreIds)
        }
    }

    fun toggleIndexingPaused() {
        if (uiState.value.indexingPaused) {
            indexingScheduler.resumeIndexing()
        } else {
            indexingScheduler.pauseIndexing()
        }
    }

    fun setRequireChargingForIndexing(requireCharging: Boolean) {
        indexingScheduler.updateChargingConstraint(requireCharging)
    }

    /** Triggers a MediaStore scan, database diff, and schedules background indexing if models are ready. */
    fun syncGallery() {
        if (isSyncing.value) return
        viewModelScope.launch {
            isSyncing.value = true
            errorMessage.value = null
            runCatching { syncGalleryUseCase() }
                .onSuccess { indexingScheduler.scheduleIfReady() }
                .onFailure { throwable ->
                    errorMessage.value = throwable.localizedMessage ?: "Failed to scan device photos."
                }
            isSyncing.value = false
        }
    }
}
