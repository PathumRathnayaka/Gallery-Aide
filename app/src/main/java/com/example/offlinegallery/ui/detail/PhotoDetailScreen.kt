package com.example.offlinegallery.ui.detail

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.example.offlinegallery.R
import com.example.offlinegallery.domain.model.PhotoItem
import com.example.offlinegallery.ui.common.DeleteTarget
import com.example.offlinegallery.ui.common.ShareHelper
import com.example.offlinegallery.ui.common.rememberPhotoDeleteController
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Stateful route for viewing a single photo and editing its searchable description/notes. */
@Composable
fun PhotoDetailRoute(
    onBack: () -> Unit,
    viewerIds: LongArray? = null,
    viewModel: PhotoDetailViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val allPhotos by viewModel.photos.collectAsStateWithLifecycle()
    val photos = remember(allPhotos, viewerIds) {
        if (viewerIds == null) allPhotos else {
            val byId = allPhotos.associateBy { it.mediaStoreId }
            viewerIds.asSequence().mapNotNull { byId[it] }.toList()
        }
    }

    val launchDelete = rememberPhotoDeleteController { deletedIds ->
        viewModel.onPhotoDeleted(deletedIds)
        onBack()
    }

    PhotoDetailScreen(
        photos = photos,
        initialPhotoId = viewModel.initialPhotoId,
        onBack = onBack,
        onShare = { item -> ShareHelper.sharePhotos(context, listOf(item.contentUri)) },
        onDelete = { item -> launchDelete(listOf(DeleteTarget(item.mediaStoreId, item.contentUri))) },
        onSaveNotes = viewModel::saveUserNotes,
        onCroppedPhotoSaved = viewModel::onCroppedPhotoSaved
    )
}

/** Full-screen photo viewer with sharing, delete, an info bottom sheet, and custom notes editor. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoDetailScreen(
    photos: List<PhotoItem>,
    initialPhotoId: Long,
    onBack: () -> Unit,
    onShare: (PhotoItem) -> Unit,
    onDelete: (PhotoItem) -> Unit,
    onSaveNotes: (Long, String) -> Unit,
    onCroppedPhotoSaved: () -> Unit
) {
    if (photos.isEmpty()) {
        Box(Modifier.fillMaxSize().background(Color.Black))
        return
    }
    val pager = rememberPagerState(
        initialPage = photos.indexOfFirst { it.mediaStoreId == initialPhotoId }.coerceAtLeast(0)
    ) { photos.size }
    val photo = photos.getOrNull(pager.currentPage)
    var showInfoSheet by remember(photo?.mediaStoreId) { mutableStateOf(false) }
    var showEditDialog by remember(photo?.mediaStoreId) { mutableStateOf(false) }
    var showCrop by remember(photo?.mediaStoreId) { mutableStateOf(false) }
    var showMore by remember(photo?.mediaStoreId) { mutableStateOf(false) }
    val photoDate = remember(photo?.dateAdded) {
        Instant.ofEpochSecond((photo?.dateAdded ?: 0L).coerceAtLeast(0L)).atZone(ZoneId.systemDefault())
    }

    Scaffold(
        containerColor = Color.Black,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(photoDate.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)), maxLines = 1)
                        Text(photoDate.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)), style = MaterialTheme.typography.bodySmall)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.back)
                        )
                    }
                }
            )
        },
        bottomBar = {
            if (photo != null) {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    Row(Modifier.fillMaxWidth().navigationBarsPadding().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
                        ViewerAction(Icons.Outlined.Share, stringResource(R.string.share), Modifier.weight(1f)) { onShare(photo) }
                        ViewerAction(Icons.Outlined.Crop, stringResource(R.string.edit_photo), Modifier.weight(1f)) { showCrop = true }
                        ViewerAction(Icons.Outlined.Delete, stringResource(R.string.delete), Modifier.weight(1f)) { onDelete(photo) }
                        Box(Modifier.weight(1f)) {
                            ViewerAction(Icons.Outlined.MoreVert, stringResource(R.string.more), Modifier.fillMaxWidth()) { showMore = true }
                            DropdownMenu(expanded = showMore, onDismissRequest = { showMore = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.photo_detail_title)) },
                                    leadingIcon = { Icon(Icons.Outlined.Info, null) },
                                    onClick = { showMore = false; showInfoSheet = true }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.edit_description)) },
                                    leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                                    onClick = { showMore = false; showEditDialog = true }
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .padding(innerPadding),
            contentAlignment = Alignment.Center
        ) {
            if (photos.isNotEmpty()) {
                HorizontalPager(
                    state = pager,
                    key = { photos[it].mediaStoreId },
                    modifier = Modifier.fillMaxSize()
                ) { page ->
                val pagePhoto = photos[page]
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(pagePhoto.contentUri)
                        .crossfade(true)
                        .build(),
                    contentDescription = pagePhoto.displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
                }
            }
        }
    }

    if (showInfoSheet && photo != null) {
        ModalBottomSheet(onDismissRequest = { showInfoSheet = false }) {
            PhotoInfoSheetContent(
                photo = photo,
                onEditNotes = {
                    showInfoSheet = false
                    showEditDialog = true
                }
            )
        }
    }

    if (showEditDialog && photo != null) {
        EditNotesDialog(
            initialNotes = photo.userNotes.orEmpty(),
            onDismiss = { showEditDialog = false },
            onSave = { updated ->
                onSaveNotes(photo.mediaStoreId, updated)
                showEditDialog = false
            }
        )
    }
    if (showCrop && photo != null) {
        CropPhotoDialog(
            photo = photo,
            onDismiss = { showCrop = false },
            onSaved = {
                showCrop = false
                onCroppedPhotoSaved()
            }
        )
    }
}

@Composable
private fun ViewerAction(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier = modifier.height(64.dp).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = null)
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

@Composable
private fun PhotoInfoSheetContent(
    photo: PhotoItem,
    onEditNotes: () -> Unit
) {
    val context = LocalContext.current
    val formattedDate = remember(photo.dateAdded) {
        Instant.ofEpochSecond(photo.dateAdded.coerceAtLeast(0L))
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM))
    }
    val formattedSize = remember(photo.sizeBytes) {
        Formatter.formatShortFileSize(context, photo.sizeBytes)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.photo_detail_title),
                style = MaterialTheme.typography.titleLarge
            )
            AssistChip(
                onClick = {},
                label = { Text(photo.indexStatus.name) }
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(R.string.ai_description_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = photo.caption ?: stringResource(R.string.ai_description_pending),
                style = MaterialTheme.typography.bodyMedium,
                color = if (photo.caption != null) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(R.string.user_notes_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = photo.userNotes ?: stringResource(R.string.user_notes_placeholder),
                style = MaterialTheme.typography.bodyMedium,
                color = if (photo.userNotes != null) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }

        OutlinedButton(onClick = onEditNotes) {
            Icon(
                imageVector = Icons.Outlined.Edit,
                contentDescription = null,
                modifier = Modifier.padding(end = 8.dp)
            )
            Text(text = stringResource(R.string.edit_description))
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.file_info_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = listOfNotNull(
                    photo.displayName,
                    photo.bucketName,
                    formattedDate,
                    formattedSize
                ).joinToString(" • "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun EditNotesDialog(
    initialNotes: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var notesText by remember(initialNotes) { mutableStateOf(initialNotes) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.edit_description)) },
        text = {
            OutlinedTextField(
                value = notesText,
                onValueChange = { notesText = it },
                label = { Text(text = stringResource(R.string.user_notes_label)) },
                placeholder = { Text(text = stringResource(R.string.user_notes_placeholder)) },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(notesText) }) {
                Text(text = stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.cancel))
            }
        }
    )
}
