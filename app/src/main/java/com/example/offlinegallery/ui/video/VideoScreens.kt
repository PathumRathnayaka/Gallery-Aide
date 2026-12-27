package com.example.offlinegallery.ui.video

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import android.util.Size
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.offlinegallery.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class DeviceVideo(val id: Long, val uri: Uri, val name: String?, val durationMs: Long)

private fun videoUri(id: Long): Uri =
    ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)

private fun canReadVideos(context: Context): Boolean {
    fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    return when {
        Build.VERSION.SDK_INT >= 34 -> granted(Manifest.permission.READ_MEDIA_VIDEO) ||
            granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= 33 -> granted(Manifest.permission.READ_MEDIA_VIDEO)
        else -> granted(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
}

private fun scanVideos(context: Context): List<DeviceVideo> {
    val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    val columns = arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.DURATION)
    val selection = if (Build.VERSION.SDK_INT >= 29) "${MediaStore.Video.Media.IS_PENDING} = 0" else null
    val videos = mutableListOf<DeviceVideo>()
    context.contentResolver.query(collection, columns, selection, null, "${MediaStore.Video.Media.DATE_ADDED} DESC")?.use { cursor ->
        while (cursor.moveToNext()) {
            val id = cursor.getLong(0)
            videos.add(DeviceVideo(id, videoUri(id), cursor.getString(1), cursor.getLong(2)))
        }
    }
    return videos
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoGalleryRoute(onBack: () -> Unit, onVideoClick: (Long) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var refresh by remember { mutableIntStateOf(0) }
    var permitted by remember { mutableStateOf(canReadVideos(context)) }
    DisposableEffect(lifecycle, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permitted = canReadVideos(context)
                refresh++
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permitted = canReadVideos(context)
        refresh++
    }
    val videos by produceState<List<DeviceVideo>?>(null, permitted, refresh) {
        value = if (permitted) withContext(Dispatchers.IO) {
            try {
                scanVideos(context)
            } catch (e: SecurityException) {
                emptyList()
            }
        } else null
    }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.videos)) },
            navigationIcon = {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) }
            }
        )
    }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            when {
                !permitted -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Text(stringResource(R.string.video_permission))
                    Button(onClick = {
                        val permissions = when {
                            Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                            Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
                            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
                        }
                        permission.launch(permissions)
                    }) { Text(stringResource(R.string.permission_grant)) }
                    TextButton(onClick = {
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                    }) { Text(stringResource(R.string.permission_open_settings)) }
                }
                videos == null -> CircularProgressIndicator()
                videos!!.isEmpty() -> Text(stringResource(R.string.video_empty))
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(112.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    items(videos!!, key = { it.id }) { video ->
                        VideoTile(video) { onVideoClick(video.id) }
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoTile(video: DeviceVideo, onClick: () -> Unit) {
    val context = LocalContext.current
    val thumbnail by produceState<android.graphics.Bitmap?>(null, video.uri) {
        value = withContext(Dispatchers.IO) {
            try {
                if (Build.VERSION.SDK_INT >= 29) context.contentResolver.loadThumbnail(video.uri, Size(256, 256), null)
                else @Suppress("DEPRECATION") MediaStore.Video.Thumbnails.getThumbnail(
                    context.contentResolver, video.id, MediaStore.Video.Thumbnails.MINI_KIND, null
                )
            } catch (e: Exception) {
                null
            }
        }
    }
    val seconds = (video.durationMs / 1000).coerceAtLeast(0)
    Box(Modifier.fillMaxWidth().aspectRatio(1f).background(Color.DarkGray).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        thumbnail?.let { Image(it.asImageBitmap(), video.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        Icon(Icons.Outlined.PlayArrow, contentDescription = video.name, tint = Color.White)
        Text(
            "${seconds / 60}:%02d".format(seconds % 60),
            color = Color.White,
            modifier = Modifier.align(Alignment.BottomEnd).background(Color.Black.copy(alpha = 0.65f)).padding(4.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoPlayerRoute(videoId: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val player = remember(context, videoId) { VideoView(context) }
    var position by rememberSaveable(videoId) { mutableIntStateOf(0) }
    var shouldPlay by rememberSaveable(videoId) { mutableStateOf(true) }
    var failed by remember(videoId) { mutableStateOf(false) }
    DisposableEffect(player, lifecycle) {
        val controller = MediaController(context)
        controller.setAnchorView(player)
        player.setMediaController(controller)
        player.setOnPreparedListener {
            if (position > 0) player.seekTo(position)
            if (shouldPlay) player.start()
        }
        player.setOnCompletionListener { shouldPlay = false; position = 0 }
        player.setOnErrorListener { _, _, _ -> failed = true; true }
        fun startPlayer() { player.setVideoURI(videoUri(videoId)) }
        fun stopPlayer() {
            position = player.currentPosition.coerceAtLeast(0)
            shouldPlay = player.isPlaying
            player.stopPlayback()
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> startPlayer()
                Lifecycle.Event.ON_STOP -> stopPlayer()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            player.stopPlayback()
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.videos)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) }
                }
            )
        },
        containerColor = Color.Black
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            AndroidView(factory = { player }, modifier = Modifier.fillMaxSize())
            if (failed) Text(stringResource(R.string.video_load_failed), color = Color.White, modifier = Modifier.padding(16.dp))
        }
    }
}
