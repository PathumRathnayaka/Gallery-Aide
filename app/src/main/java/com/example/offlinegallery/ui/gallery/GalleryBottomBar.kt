package com.example.offlinegallery.ui.gallery

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.example.offlinegallery.R

enum class GalleryTab { PHOTOS, ALBUMS, VIDEOS }

@Composable
fun GalleryBottomBar(selected: GalleryTab, onSelect: (GalleryTab) -> Unit) {
    NavigationBar {
        listOf(
            Triple(GalleryTab.PHOTOS, R.string.photos_tab, Icons.Outlined.Photo),
            Triple(GalleryTab.ALBUMS, R.string.albums_tab, Icons.Outlined.Folder),
            Triple(GalleryTab.VIDEOS, R.string.videos, Icons.Outlined.VideoLibrary)
        ).forEach { (tab, label, icon) ->
            NavigationBarItem(
                selected = selected == tab,
                onClick = { onSelect(tab) },
                icon = { Icon(icon, contentDescription = null) },
                label = { Text(stringResource(label)) }
            )
        }
    }
}
