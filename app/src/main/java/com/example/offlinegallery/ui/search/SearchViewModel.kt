package com.example.offlinegallery.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.offlinegallery.data.preferences.UserPreferencesRepository
import com.example.offlinegallery.domain.model.SearchResult
import com.example.offlinegallery.domain.repository.PhotoRepository
import com.example.offlinegallery.domain.repository.SearchRepository
import com.example.offlinegallery.domain.usecase.HybridSearchUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** UI state backing the offline semantic + lexical search screen. */
data class SearchUiState(
    val query: String = "",
    val results: List<SearchResult> = emptyList(),
    val selectedPhotoIds: Set<Long> = emptySet(),
    val recentSearches: List<String> = emptyList(),
    val quickFilters: List<String> = DEFAULT_QUICK_FILTERS,
    val isSearching: Boolean = false,
    val errorMessage: String? = null
) {
    val isSelectionMode: Boolean
        get() = selectedPhotoIds.isNotEmpty()

    companion object {
        val DEFAULT_QUICK_FILTERS = listOf("People", "Vehicles", "Camera", "Outdoor", "Pets")
    }
}

/** ViewModel executing sub-second hybrid search and managing recent query history. */
@OptIn(FlowPreview::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val hybridSearchUseCase: HybridSearchUseCase,
    private val photoRepository: PhotoRepository,
    private val searchRepository: SearchRepository,
    private val preferencesRepository: UserPreferencesRepository
) : ViewModel() {

    private val queryFlow = MutableStateFlow("")
    private val resultsFlow = MutableStateFlow<List<SearchResult>>(emptyList())
    private val selectedIdsFlow = MutableStateFlow<Set<Long>>(emptySet())
    private val isSearchingFlow = MutableStateFlow(false)
    private val errorFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<SearchUiState> = combine(
        queryFlow,
        resultsFlow,
        selectedIdsFlow,
        preferencesRepository.preferences,
        isSearchingFlow,
        errorFlow
    ) { values ->
        val query = values[0] as String
        @Suppress("UNCHECKED_CAST")
        val results = values[1] as List<SearchResult>
        @Suppress("UNCHECKED_CAST")
        val selectedIds = values[2] as Set<Long>
        val prefs = values[3] as com.example.offlinegallery.data.preferences.UserPreferences
        val isSearching = values[4] as Boolean
        val error = values[5] as String?

        SearchUiState(
            query = query,
            results = results,
            selectedPhotoIds = selectedIds,
            recentSearches = prefs.recentSearches,
            isSearching = isSearching,
            errorMessage = error
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SearchUiState()
    )

    init {
        viewModelScope.launch {
            searchRepository.warmVectorCache()
        }

        queryFlow
            .debounce(250L)
            .distinctUntilChanged()
            .onEach { query -> executeSearch(query) }
            .launchIn(viewModelScope)
    }

    fun onQueryChanged(newQuery: String) {
        queryFlow.value = newQuery
    }

    fun onSearchSubmitted(explicitQuery: String = queryFlow.value) {
        val trimmed = explicitQuery.trim()
        queryFlow.value = trimmed
        if (trimmed.isNotEmpty()) {
            viewModelScope.launch {
                preferencesRepository.addRecentSearch(trimmed)
                executeSearch(trimmed)
            }
        }
    }

    fun clearQuery() {
        queryFlow.value = ""
        resultsFlow.value = emptyList()
        selectedIdsFlow.value = emptySet()
        errorFlow.value = null
    }

    fun togglePhotoSelection(mediaStoreId: Long) {
        val current = selectedIdsFlow.value
        selectedIdsFlow.value = if (mediaStoreId in current) {
            current - mediaStoreId
        } else {
            current + mediaStoreId
        }
    }

    fun clearSelection() {
        selectedIdsFlow.value = emptySet()
    }

    fun onPhotosDeleted(mediaStoreIds: List<Long>) {
        if (mediaStoreIds.isEmpty()) return
        val deletedSet = mediaStoreIds.toSet()
        selectedIdsFlow.value = selectedIdsFlow.value - deletedSet
        resultsFlow.value = resultsFlow.value.filterNot { it.photo.mediaStoreId in deletedSet }
        viewModelScope.launch {
            photoRepository.removeDeletedPhotos(mediaStoreIds)
        }
    }

    fun clearRecentSearches() {
        viewModelScope.launch {
            preferencesRepository.clearRecentSearches()
        }
    }

    private suspend fun executeSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            resultsFlow.value = emptyList()
            isSearchingFlow.value = false
            errorFlow.value = null
            return
        }

        isSearchingFlow.value = true
        errorFlow.value = null
        runCatching { hybridSearchUseCase(trimmed) }
            .onSuccess { results -> resultsFlow.value = results }
            .onFailure { err ->
                errorFlow.value = err.localizedMessage ?: "Search failed."
            }
        isSearchingFlow.value = false
    }
}
