package com.example.offlinegallery.ui.settings

import android.content.Context
import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.offlinegallery.R
import com.example.offlinegallery.data.local.db.AppDatabase
import com.example.offlinegallery.data.local.db.IndexPayloadSize
import com.example.offlinegallery.data.local.db.PhotoDao
import com.example.offlinegallery.data.modelmanager.ModelManifest
import com.example.offlinegallery.data.preferences.UserPreferences
import com.example.offlinegallery.data.preferences.UserPreferencesRepository
import com.example.offlinegallery.ui.onboarding.ModelSetupViewModel
import com.example.offlinegallery.ui.onboarding.ModelSetupSheet
import com.example.offlinegallery.worker.PhotoIndexingScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

data class FeatureStorage(
    val payload: IndexPayloadSize,
    val databaseBytes: Long,
    val modelBytes: Long
)

sealed interface StorageState {
    data object Loading : StorageState
    data object Failed : StorageState
    data class Ready(val storage: FeatureStorage) : StorageState
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: PhotoDao,
    preferences: UserPreferencesRepository,
    private val scheduler: PhotoIndexingScheduler
) : ViewModel() {
    val prefs = preferences.preferences.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPreferences()
    )
    private val _storage = MutableStateFlow<StorageState>(StorageState.Loading)
    val storage = _storage.asStateFlow()

    fun setChargingOnly(enabled: Boolean) = scheduler.updateChargingConstraint(enabled)

    fun refreshStorage() {
        viewModelScope.launch {
            _storage.value = StorageState.Loading
            try {
                val result = withContext(Dispatchers.IO) {
                    val payload = dao.getIndexPayloadSize()
                    val db = context.getDatabasePath(AppDatabase.DATABASE_NAME)
                    val databaseBytes = listOf(db, File(db.path + "-wal"), File(db.path + "-shm"))
                        .sumOf { if (it.exists()) it.length() else 0L }
                    val models = File(context.filesDir, ModelManifest.MODELS_DIR_NAME)
                    val modelBytes = if (models.exists()) models.walkTopDown().filter { it.isFile }.sumOf { it.length() } else 0L
                    FeatureStorage(payload, databaseBytes, modelBytes)
                }
                _storage.value = StorageState.Ready(result)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _storage.value = StorageState.Failed
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsPage(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(title) },
            navigationIcon = {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) }
            }
        )
    }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) { content() }
    }
}

@Composable
private fun SettingsLink(title: String, summary: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(summary) },
        trailingContent = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null) },
        modifier = Modifier.clickable(onClick = onClick)
    )
    HorizontalDivider()
}

@Composable
fun SettingsRoute(onBack: () -> Unit, onOfflineAi: () -> Unit, onStorage: () -> Unit) {
    SettingsPage(stringResource(R.string.settings_page_title), onBack) {
        SettingsLink(stringResource(R.string.offline_ai_settings), stringResource(R.string.offline_ai_summary), onOfflineAi)
        SettingsLink(stringResource(R.string.index_storage_title), stringResource(R.string.index_storage_summary), onStorage)
    }
}

@Composable
fun OfflineAiSettingsRoute(
    onBack: () -> Unit,
    settings: SettingsViewModel = hiltViewModel(),
    models: ModelSetupViewModel = hiltViewModel()
) {
    val prefs by settings.prefs.collectAsStateWithLifecycle()
    val modelState by models.uiState.collectAsStateWithLifecycle()
    var showModels by remember { mutableStateOf(false) }
    SettingsPage(stringResource(R.string.offline_ai_settings), onBack) {
        ListItem(
            headlineContent = { Text(stringResource(R.string.indexing_require_charging)) },
            trailingContent = { Switch(prefs.requireChargingForIndexing, settings::setChargingOnly) }
        )
        HorizontalDivider()
        ListItem(
            headlineContent = { Text(stringResource(R.string.model_setup_title)) },
            supportingContent = { Text(stringResource(if (modelState.snapshot.allModelsReady) R.string.model_setup_ready else R.string.offline_ai_summary)) }
        )
        if (!modelState.snapshot.allModelsReady) {
            Button(
                onClick = { showModels = true },
                modifier = Modifier.padding(horizontal = 16.dp)
            ) { Text(stringResource(R.string.model_setup_banner_action)) }
        }
    }
    if (showModels) ModelSetupSheet(modelState, { showModels = false }, models)
}

@Composable
fun StorageSettingsRoute(onBack: () -> Unit, settings: SettingsViewModel = hiltViewModel()) {
    val state by settings.storage.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(Unit) { settings.refreshStorage() }
    SettingsPage(stringResource(R.string.index_storage_title), onBack) {
        when (val current = state) {
            StorageState.Loading -> CircularProgressIndicator(Modifier.padding(16.dp))
            StorageState.Failed -> Text(stringResource(R.string.storage_load_failed), Modifier.padding(16.dp))
            is StorageState.Ready -> {
                val data = current.storage
                Text(
                    stringResource(R.string.indexed_photos_count, data.payload.indexedCount),
                    Modifier.padding(16.dp),
                    style = MaterialTheme.typography.titleMedium
                )
                StorageRow(
                    stringResource(R.string.feature_storage_total),
                    Formatter.formatFileSize(context, data.databaseBytes + data.modelBytes)
                )
                StorageRow(stringResource(R.string.caption_storage), Formatter.formatFileSize(context, data.payload.captionBytes))
                StorageRow(stringResource(R.string.ocr_storage), Formatter.formatFileSize(context, data.payload.ocrBytes))
                StorageRow(stringResource(R.string.embedding_storage), Formatter.formatFileSize(context, data.payload.embeddingBytes))
                StorageRow(stringResource(R.string.database_storage), Formatter.formatFileSize(context, data.databaseBytes))
                StorageRow(stringResource(R.string.model_storage), Formatter.formatFileSize(context, data.modelBytes))
                Text(stringResource(R.string.storage_explanation), Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
            }
        }
        Button(onClick = settings::refreshStorage, modifier = Modifier.padding(16.dp)) {
            Text(stringResource(R.string.refresh_storage))
        }
    }
}

@Composable
private fun StorageRow(label: String, value: String) {
    ListItem(headlineContent = { Text(label) }, trailingContent = { Text(value) })
    HorizontalDivider()
}
