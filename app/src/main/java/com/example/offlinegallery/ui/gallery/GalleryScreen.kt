package com.example.offlinegallery.ui.gallery

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import com.example.offlinegallery.R
import com.example.offlinegallery.domain.model.IndexingStats
import com.example.offlinegallery.ui.common.DeleteTarget
import com.example.offlinegallery.ui.common.SelectablePhotoTile
import com.example.offlinegallery.ui.common.ShareHelper
import com.example.offlinegallery.ui.common.rememberPhotoDeleteController
import com.example.offlinegallery.ui.onboarding.ModelSetupBanner
import com.example.offlinegallery.ui.onboarding.ModelSetupSheet
import com.example.offlinegallery.ui.onboarding.ModelSetupUiState
import com.example.offlinegallery.ui.onboarding.ModelSetupViewModel
import com.example.offlinegallery.worker.IndexingWorkSnapshot

/** Stateful route handling permissions, MediaStore sync, multi-select sharing, and model setup. */
@Composable
fun GalleryRoute(
    onPhotoClick: (Long, List<Long>) -> Unit,
    onSearchClick: () -> Unit,
    onVideosClick: () -> Unit,
    viewModel: GalleryViewModel = hiltViewModel(),
    modelSetupViewModel: ModelSetupViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val modelSetupState by modelSetupViewModel.uiState.collectAsStateWithLifecycle()
    var showModelSheet by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }

    val mediaPermission = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, mediaPermission) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
    }

    LaunchedEffect(hasPermission) {
        if (hasPermission) {
            viewModel.onPermissionGranted()
        }
    }

    BackHandler(enabled = uiState.isSelectionMode) {
        viewModel.clearSelection()
    }

    val launchDelete = rememberPhotoDeleteController(onDeleted = viewModel::onPhotosDeleted)

    GalleryScreen(
        hasPermission = hasPermission,
        uiState = uiState,
        modelSetupState = modelSetupState,
        onRequestPermission = { permissionLauncher.launch(mediaPermission) },
        onOpenSettings = {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
            }
            context.startActivity(intent)
        },
        onRefresh = { viewModel.syncGallery() },
        onGroupingModeChange = viewModel::setGroupingMode,
        onPhotoClick = { mediaStoreId ->
            if (uiState.isSelectionMode) {
                viewModel.togglePhotoSelection(mediaStoreId)
            } else {
                onPhotoClick(mediaStoreId, uiState.sections.flatMap { it.photos }.map { it.mediaStoreId })
            }
        },
        onPhotoLongClick = viewModel::togglePhotoSelection,
        onSelectAll = viewModel::selectAllVisible,
        onClearSelection = viewModel::clearSelection,
        onShareSelected = {
            val selectedUris = uiState.sections.asSequence()
                .flatMap { it.photos.asSequence() }
                .filter { it.mediaStoreId in uiState.selectedPhotoIds }
                .map { it.contentUri }
                .distinct()
                .toList()
            ShareHelper.sharePhotos(context, selectedUris)
        },
        onDeleteSelected = {
            val targets = uiState.sections.asSequence()
                .flatMap { it.photos.asSequence() }
                .filter { it.mediaStoreId in uiState.selectedPhotoIds }
                .distinctBy { it.mediaStoreId }
                .map { DeleteTarget(it.mediaStoreId, it.contentUri) }
                .toList()
            launchDelete(targets)
        },
        onSearchClick = onSearchClick,
        onVideosClick = onVideosClick,
        onOpenModelSetup = { showModelSheet = true },
        onOpenAiSettings = { showSettingsDialog = true },
        onToggleIndexingPaused = viewModel::toggleIndexingPaused,
        onStartOrResumeModelDownload = modelSetupViewModel::startOrResumeDownload,
        onPauseModelDownload = modelSetupViewModel::pauseDownload
    )

    if (showModelSheet) {
        ModelSetupSheet(
            uiState = modelSetupState,
            onWifiOnlyChanged = modelSetupViewModel::setWifiOnly,
            onStartOrResume = modelSetupViewModel::startOrResumeDownload,
            onPause = modelSetupViewModel::pauseDownload,
            onDismiss = { showModelSheet = false }
        )
    }

    if (showSettingsDialog) {
        OfflineAiSettingsDialog(
            wifiOnlyDownload = modelSetupState.wifiOnlyDownload,
            requireChargingForIndexing = uiState.requireChargingForIndexing,
            onWifiOnlyChanged = modelSetupViewModel::setWifiOnly,
            onRequireChargingChanged = viewModel::setRequireChargingForIndexing,
            onDismiss = { showSettingsDialog = false }
        )
    }
}

/** Stateless gallery UI displaying search entry, selection sharing, indexing controls, and grouped grid. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    hasPermission: Boolean,
    uiState: GalleryUiState,
    modelSetupState: ModelSetupUiState,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    onRefresh: () -> Unit,
    onGroupingModeChange: (GalleryGroupingMode) -> Unit,
    onPhotoClick: (Long) -> Unit,
    onPhotoLongClick: (Long) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onShareSelected: () -> Unit,
    onDeleteSelected: () -> Unit,
    onSearchClick: () -> Unit,
    onVideosClick: () -> Unit,
    onOpenModelSetup: () -> Unit,
    onOpenAiSettings: () -> Unit,
    onToggleIndexingPaused: () -> Unit,
    onStartOrResumeModelDownload: () -> Unit,
    onPauseModelDownload: () -> Unit
) {
    Scaffold(
        topBar = {
            if (uiState.isSelectionMode) {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(
                                R.string.selected_count_format,
                                uiState.selectedPhotoIds.size
                            )
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onClearSelection) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = stringResource(R.string.clear_selection)
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = onSelectAll) {
                            Icon(
                                imageVector = Icons.Outlined.SelectAll,
                                contentDescription = stringResource(R.string.select_all)
                            )
                        }
                        IconButton(onClick = onShareSelected) {
                            Icon(
                                imageVector = Icons.Outlined.Share,
                                contentDescription = stringResource(R.string.share)
                            )
                        }
                        IconButton(onClick = onDeleteSelected) {
                            Icon(
                                imageVector = Icons.Outlined.Delete,
                                contentDescription = stringResource(R.string.delete)
                            )
                        }
                    }
                )
            } else {
                TopAppBar(
                    title = { Text(text = stringResource(R.string.app_name)) },
                    actions = {
                        IconButton(onClick = onVideosClick) {
                            Icon(Icons.Outlined.VideoLibrary, contentDescription = stringResource(R.string.videos))
                        }
                        if (hasPermission) {
                            IconButton(onClick = onSearchClick) {
                                Icon(
                                    imageVector = Icons.Outlined.Search,
                                    contentDescription = stringResource(R.string.search_title)
                                )
                            }
                        }
                        IconButton(onClick = onOpenModelSetup) {
                            Icon(
                                imageVector = if (modelSetupState.snapshot.allModelsReady) {
                                    Icons.Outlined.CloudDone
                                } else {
                                    Icons.Outlined.CloudDownload
                                },
                                contentDescription = stringResource(R.string.model_setup_title)
                            )
                        }
                        IconButton(onClick = onOpenAiSettings) {
                            Icon(
                                imageVector = Icons.Outlined.Settings,
                                contentDescription = stringResource(R.string.settings_title)
                            )
                        }
                        if (hasPermission) {
                            IconButton(onClick = onRefresh, enabled = !uiState.isSyncing) {
                                Icon(
                                    imageVector = Icons.Outlined.Refresh,
                                    contentDescription = stringResource(R.string.refresh_gallery)
                                )
                            }
                        }
                    }
                )
            }
        }
    ) { innerPadding ->
        if (!hasPermission) {
            PermissionPrompt(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                onRequestPermission = onRequestPermission,
                onOpenSettings = onOpenSettings
            )
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (uiState.isSyncing) {
                Text(
                    text = stringResource(R.string.gallery_scanning_photos),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                )
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            IndexingStatusStrip(
                stats = uiState.indexingStats,
                indexingPaused = uiState.indexingPaused,
                modelsReady = modelSetupState.snapshot.allModelsReady,
                groupingMode = uiState.groupingMode,
                onToggleIndexingPaused = onToggleIndexingPaused,
                onGroupingModeChange = onGroupingModeChange
            )

            IndexingWorkProgress(
                work = uiState.indexingWork,
                indexingPaused = uiState.indexingPaused,
                requireCharging = uiState.requireChargingForIndexing
            )

            ModelSetupBanner(
                uiState = modelSetupState,
                onOpenSetup = onOpenModelSetup,
                onStartOrResume = onStartOrResumeModelDownload,
                onPause = onPauseModelDownload
            )

            uiState.errorMessage?.let { error ->
                Text(
                    text = error,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }

            if (uiState.sections.isEmpty() && !uiState.isSyncing) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.gallery_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                GroupedPhotoGrid(
                    sections = uiState.sections,
                    inSelectionMode = uiState.isSelectionMode,
                    selectedPhotoIds = uiState.selectedPhotoIds,
                    onPhotoClick = onPhotoClick,
                    onPhotoLongClick = onPhotoLongClick,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
private fun IndexingWorkProgress(
    work: IndexingWorkSnapshot,
    indexingPaused: Boolean,
    requireCharging: Boolean
) {
    val state = work.state
    val active = state == WorkInfo.State.RUNNING ||
        state == WorkInfo.State.ENQUEUED ||
        state == WorkInfo.State.BLOCKED

    val message = when {
        indexingPaused -> stringResource(R.string.indexing_paused_status)
        state == WorkInfo.State.FAILED -> stringResource(
            R.string.indexing_failed_status,
            work.error ?: stringResource(R.string.indexing_unknown_error)
        )
        state == WorkInfo.State.CANCELLED -> stringResource(R.string.indexing_stopped_status)
        state == WorkInfo.State.ENQUEUED || state == WorkInfo.State.BLOCKED -> stringResource(
            if (requireCharging) R.string.indexing_waiting_charger else R.string.indexing_waiting_constraints
        )
        state == WorkInfo.State.RUNNING -> work.stage ?: stringResource(R.string.indexing_running_status)
        else -> null
    } ?: return

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Text(
            text = message,
            style = MaterialTheme.typography.labelSmall,
            color = if (state == WorkInfo.State.FAILED) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (active && !indexingPaused) {
            if (state == WorkInfo.State.RUNNING && work.total > 0) {
                LinearProgressIndicator(
                    progress = { (work.indexed.toFloat() / work.total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun IndexingStatusStrip(
    stats: IndexingStats,
    indexingPaused: Boolean,
    modelsReady: Boolean,
    groupingMode: GalleryGroupingMode,
    onToggleIndexingPaused: () -> Unit,
    onGroupingModeChange: (GalleryGroupingMode) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(
                        R.string.indexing_status_format,
                        stats.indexedPhotos,
                        stats.totalPhotos
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (modelsReady && stats.indexedPhotos < stats.totalPhotos) {
                    IconButton(onClick = onToggleIndexingPaused) {
                        Icon(
                            imageVector = if (indexingPaused) {
                                Icons.Outlined.PlayArrow
                            } else {
                                Icons.Outlined.Pause
                            },
                            contentDescription = stringResource(
                                if (indexingPaused) R.string.indexing_resume else R.string.indexing_pause
                            )
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = groupingMode == GalleryGroupingMode.BY_DATE,
                    onClick = { onGroupingModeChange(GalleryGroupingMode.BY_DATE) },
                    label = { Text(text = stringResource(R.string.group_by_date)) }
                )
                FilterChip(
                    selected = groupingMode == GalleryGroupingMode.BY_FOLDER,
                    onClick = { onGroupingModeChange(GalleryGroupingMode.BY_FOLDER) },
                    label = { Text(text = stringResource(R.string.group_by_folder)) }
                )
            }
        }
    }
}

@Composable
private fun OfflineAiSettingsDialog(
    wifiOnlyDownload: Boolean,
    requireChargingForIndexing: Boolean,
    onWifiOnlyChanged: (Boolean) -> Unit,
    onRequireChargingChanged: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.settings_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.model_wifi_only),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(checked = wifiOnlyDownload, onCheckedChange = onWifiOnlyChanged)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.indexing_require_charging),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = requireChargingForIndexing,
                        onCheckedChange = onRequireChargingChanged
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.save))
            }
        }
    )
}

@Composable
private fun GroupedPhotoGrid(
    sections: List<GallerySection>,
    inSelectionMode: Boolean,
    selectedPhotoIds: Set<Long>,
    onPhotoClick: (Long) -> Unit,
    onPhotoLongClick: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 112.dp),
        modifier = modifier,
        contentPadding = PaddingValues(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        sections.forEach { section ->
            item(
                key = section.key,
                span = { GridItemSpan(maxLineSpan) }
            ) {
                Text(
                    text = section.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }

            items(
                items = section.photos,
                key = { photo -> "${section.key}_${photo.mediaStoreId}" }
            ) { photo ->
                SelectablePhotoTile(
                    contentUri = photo.contentUri,
                    contentDescription = photo.displayName,
                    inSelectionMode = inSelectionMode,
                    isSelected = photo.mediaStoreId in selectedPhotoIds,
                    onClick = { onPhotoClick(photo.mediaStoreId) },
                    onLongClick = { onPhotoLongClick(photo.mediaStoreId) }
                )
            }
        }
    }
}

@Composable
private fun PermissionPrompt(
    modifier: Modifier = Modifier,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Column(
        modifier = modifier.padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Outlined.PhotoLibrary,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(56.dp)
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.permission_title),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.permission_rationale),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(onClick = onRequestPermission) {
            Text(text = stringResource(R.string.permission_grant))
        }
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(onClick = onOpenSettings) {
            Text(text = stringResource(R.string.permission_open_settings))
        }
    }
}
