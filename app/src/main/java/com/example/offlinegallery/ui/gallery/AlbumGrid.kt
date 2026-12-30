package com.example.offlinegallery.ui.gallery

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.example.offlinegallery.R
import com.example.offlinegallery.domain.model.PhotoItem

@Composable
internal fun AlbumGrid(
    photos: List<PhotoItem>,
    onAlbumClick: (String) -> Unit,
    onAllPhotos: () -> Unit,
    modifier: Modifier = Modifier
) {
    val folders = remember(photos) {
        photos.groupBy { it.bucketName.orEmpty() }.entries.sortedBy { it.key.lowercase() }
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(112.dp),
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (photos.isNotEmpty()) {
            item(key = "all-photos") {
                AlbumTile(stringResource(R.string.all_photos), photos.first(), photos.size, onAllPhotos)
            }
        }
        items(folders, key = { "folder:" + it.key }) { folder ->
            AlbumTile(
                folder.key.ifBlank { stringResource(R.string.unknown_folder) },
                folder.value.first(), folder.value.size
            ) { onAlbumClick(folder.key) }
        }
    }
}

@Composable
private fun AlbumTile(name: String, cover: PhotoItem, count: Int, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        AsyncImage(
            model = cover.contentUri,
            contentDescription = name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
        )
        Text(name, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleSmall,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(count.toString(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
