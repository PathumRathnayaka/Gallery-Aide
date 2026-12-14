package com.example.offlinegallery.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import com.example.offlinegallery.data.modelmanager.ModelProvisioningScheduler
import com.example.offlinegallery.data.modelmanager.ModelProvisioningSnapshot
import com.example.offlinegallery.data.modelmanager.ModelStorageManager
import com.example.offlinegallery.data.preferences.UserPreferencesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** UI state for the non-blocking offline AI model setup banner & bottom sheet. */
data class ModelSetupUiState(
    val snapshot: ModelProvisioningSnapshot,
    val wifiOnlyDownload: Boolean = true,
    val workState: WorkInfo.State? = null
) {
    val isDownloading: Boolean
        get() = workState == WorkInfo.State.RUNNING || workState == WorkInfo.State.ENQUEUED

    val overallProgress: Float
        get() {
            val total = snapshot.artifacts.sumOf { it.totalBytes }.coerceAtLeast(1L)
            val downloaded = snapshot.artifacts.sumOf { it.downloadedBytes }
            return (downloaded.toFloat() / total).coerceIn(0f, 1f)
        }
}

/** ViewModel managing AI model download preferences, WorkManager scheduling, and storage state. */
@HiltViewModel
class ModelSetupViewModel @Inject constructor(
    private val storageManager: ModelStorageManager,
    private val preferencesRepository: UserPreferencesRepository,
    private val scheduler: ModelProvisioningScheduler
) : ViewModel() {

    val uiState: StateFlow<ModelSetupUiState> = combine(
        storageManager.snapshot,
        preferencesRepository.preferences,
        scheduler.observeWorkState()
    ) { snapshot, prefs, workState ->
        ModelSetupUiState(
            snapshot = snapshot,
            wifiOnlyDownload = prefs.wifiOnlyDownload,
            workState = workState
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ModelSetupUiState(snapshot = storageManager.snapshot.value)
    )

    fun setWifiOnly(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setWifiOnlyDownload(enabled)
            if (uiState.value.isDownloading) {
                scheduler.startOrResumeDownload(wifiOnly = enabled)
            }
        }
    }

    fun startOrResumeDownload() {
        viewModelScope.launch {
            val wifiOnly = preferencesRepository.getSnapshot().wifiOnlyDownload
            scheduler.startOrResumeDownload(wifiOnly = wifiOnly)
        }
    }

    fun pauseDownload() {
        scheduler.pauseDownload()
    }
}
