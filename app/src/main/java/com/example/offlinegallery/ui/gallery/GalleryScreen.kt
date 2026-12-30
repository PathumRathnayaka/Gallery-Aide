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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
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
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
    selectedTab: GalleryTab,
    onTabSelected: (GalleryTab) -> Unit,
    onSettingsClick: () -> Unit,
    viewModel: GalleryViewModel = hiltViewModel(),
    modelSetupViewModel: ModelSetupViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val modelSetupState by modelSetupViewModel.uiState.collectAsStateWithLifecycle()
    var showModelSheet by remember { mutableStateOf(false) }
    var selectedAlbum by rememberSaveable { mutableStateOf<String?>(null) }
    val visiblePhotos = remember(uiState.sections, selectedAlbum) {
        uiState.sections.flatMap { it.photos }.filter {
            selectedAlbum == null || it.bucketName.orEmpty() == selectedAlbum
        }
    }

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

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(hasPermission) {
        if (hasPermission) {
            viewModel.onPermissionGranted()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                val prompts = context.getSharedPreferences("notification_prompt", android.content.Context.MODE_PRIVATE)
                if (!prompts.getBoolean("requested", false)) {
                    prompts.edit().putBoolean("requested", true).apply()
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
    }

    BackHandler(enabled = uiState.isSelectionMode) {
        viewModel.clearSelection()
    }
    BackHandler(enabled = selectedAlbum != null && !uiState.isSelectionMode) { selectedAlbum = null }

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
        selectedTab = selectedTab,
        selectedAlbum = selectedAlbum,
        onTabSelected = { selectedAlbum = null; onTabSelected(it) },
        onAlbumClick = { selectedAlbum = it },
        onAlbumBack = { selectedAlbum = null },
        onPhotoClick = { mediaStoreId ->
            if (uiState.isSelectionMode) {
                viewModel.togglePhotoSelection(mediaStoreId)
            } else {
                onPhotoClick(mediaStoreId, visiblePhotos.map { it.mediaStoreId })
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
        onOpenModelSetup = { showModelSheet = true },
        onOpenAiSettings = onSettingsClick,
        onToggleIndexingPaused = viewModel::toggleIndexingPaused,
    )

    if (showModelSheet) {
        ModelSetupSheet(
            uiState = modelSetupState,
            viewModel = modelSetupViewModel,
            onDismiss = { showModelSheet = false }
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
    selectedTab: GalleryTab,
    selectedAlbum: String?,
    onTabSelected: (GalleryTab) -> Unit,
    onAlbumClick: (String) -> Unit,
    onAlbumBack: () -> Unit,
    onPhotoClick: (Long) -> Unit,
    onPhotoLongClick: (Long) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onShareSelected: () -> Unit,
    onDeleteSelected: () -> Unit,
    onSearchClick: () -> Unit,
    onOpenModelSetup: () -> Unit,
    onOpenAiSettings: () -> Unit,
    onToggleIndexingPaused: () -> Unit,
) {
    Scaffold(
        bottomBar = {
            if (!uiState.isSelectionMode) GalleryBottomBar(selectedTab, onTabSelected)
        },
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
                val compact = LocalConfiguration.current.screenWidthDp < 480 ||
                    LocalConfiguration.current.fontScale > 1.2f
                var showMenu by remember { mutableStateOf(false) }
                TopAppBar(
                    title = {
                        Text(
                            text = selectedAlbum?.ifBlank { stringResource(R.string.unknown_folder) }
                                ?: stringResource(if (selectedTab == GalleryTab.ALBUMS) R.string.albums_tab else R.string.photos_tab),
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        if (selectedAlbum != null) IconButton(onClick = onAlbumBack) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = stringResource(R.string.back))
                        }
                    },
                    actions = {
                        if (hasPermission) {
                            IconButton(onClick = onSearchClick) {
                                Icon(
                                    imageVector = Icons.Outlined.Search,
                                    contentDescription = stringResource(R.string.search_title)
                                )
                            }
                        }
                        if (!compact) IconButton(onClick = onOpenModelSetup) {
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
                        if (hasPermission && !compact) {
                            IconButton(onClick = onRefresh, enabled = !uiState.isSyncing) {
                                Icon(
                                    imageVector = Icons.Outlined.Refresh,
                                    contentDescription = stringResource(R.string.refresh_gallery)
                                )
                            }
                        }
                        if (compact) {
                            Box {
                                IconButton(onClick = { showMenu = true }) {
                                    Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.more))
                                }
                                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                                    DropdownMenuItem(text = { Text(stringResource(R.string.model_setup_title)) },
                                        onClick = { showMenu = false; onOpenModelSetup() })
                                    if (hasPermission) DropdownMenuItem(text = { Text(stringResource(R.string.refresh_gallery)) },
                                        onClick = { showMenu = false; onRefresh() })
                                }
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
                onToggleIndexingPaused = onToggleIndexingPaused
            )

            IndexingWorkProgress(
                work = uiState.indexingWork,
                indexingPaused = uiState.indexingPaused,
                requireCharging = uiState.requireChargingForIndexing
            )

            ModelSetupBanner(
                uiState = modelSetupState,
                onOpenSetup = onOpenModelSetup
            )

            uiState.errorMessage?.let { error ->
                Text(
                    text = error,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }

            if (selectedTab == GalleryTab.ALBUMS && selectedAlbum == null) {
                AlbumGrid(
                    photos = uiState.sections.flatMap { it.photos },
                    onAlbumClick = onAlbumClick,
                    onAllPhotos = { onTabSelected(GalleryTab.PHOTOS) },
                    modifier = Modifier.weight(1f)
                )
            } else if (uiState.sections.isEmpty() && !uiState.isSyncing) {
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
                    sections = if (selectedAlbum == null) uiState.sections else uiState.sections.mapNotNull { section ->
                        val photos = section.photos.filter { it.bucketName.orEmpty() == selectedAlbum }
                        if (photos.isEmpty()) null else section.copy(photos = photos)
                    },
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
    onToggleIndexingPaused: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(
                        R.string.indexing_status_format,
                        stats.indexedPhotos,
                        stats.totalPhotos
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (stats.indexedPhotos < stats.totalPhotos) {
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

        }
    }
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
