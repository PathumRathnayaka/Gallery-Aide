package com.example.offlinegallery.ui.video

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import android.util.TypedValue
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.FastRewind
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.offlinegallery.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

private fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

private fun readSubtitles(context: Context, uri: Uri): List<SubtitleCue> {
    val text = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { reader ->
        val result = StringBuilder()
        val buffer = CharArray(8192)
        while (true) {
            val count = reader.read(buffer)
            if (count < 0) break
            require(result.length + count <= 4_000_000)
            result.append(buffer, 0, count)
        }
        result.toString()
    } ?: error("Could not open subtitle file")
    return SubtitleParser.parse(text)
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun VideoPlayerRoute(videoId: Long, onBack: () -> Unit, sourceUri: Uri? = null) {
    val context = LocalContext.current
    val activity = context.activity()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val source = remember(videoId, sourceUri) { sourceUri ?: videoUri(videoId) }
    val prefs = remember(context) { context.getSharedPreferences("subtitle_style", Context.MODE_PRIVATE) }
    val audio = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val title by produceState<String?>(null, source) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.query(source, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0) else null }
            }.getOrNull()
        }
    }
    val player = remember(context, source) {
        val renderers = DefaultRenderersFactory(context).setEnableDecoderFallback(true)
        ExoPlayer.Builder(context, renderers).build()
    }
    var position by rememberSaveable(videoId) { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var playWhenReady by rememberSaveable(videoId) { mutableStateOf(true) }
    var playing by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var controls by remember { mutableStateOf(true) }
    var locked by rememberSaveable { mutableStateOf(false) }
    var immersive by rememberSaveable { mutableStateOf(false) }
    var interaction by remember { mutableIntStateOf(0) }
    var seeking by remember { mutableStateOf(false) }
    var showSubtitles by remember { mutableStateOf(false) }
    var subtitleUri by rememberSaveable(videoId) { mutableStateOf<String?>(null) }
    var subtitleEnabled by rememberSaveable(videoId) { mutableStateOf(true) }
    var fontSize by remember { mutableFloatStateOf(prefs.getFloat("size", 22f).coerceIn(12f, 48f)) }
    var fontColor by remember { mutableIntStateOf(prefs.getInt("font_color", Color.White.toArgb())) }
    var backgroundEnabled by remember { mutableStateOf(prefs.getBoolean("background", true)) }
    var backgroundOpacity by remember { mutableFloatStateOf(prefs.getFloat("opacity", 0.75f).coerceIn(0f, 1f)) }
    var offsetMs by rememberSaveable(videoId) { mutableIntStateOf(0) }
    var hud by remember { mutableStateOf<String?>(null) }
    var brightness by remember(activity) {
        val windowValue = activity?.window?.attributes?.screenBrightness ?: -1f
        val systemValue = runCatching { Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f }.getOrDefault(0.5f)
        mutableFloatStateOf((if (windowValue >= 0f) windowValue else systemValue).coerceIn(0.01f, 1f))
    }
    val cues by produceState<List<SubtitleCue>>(emptyList(), subtitleUri) {
        val uri = subtitleUri
        value = if (uri == null) emptyList() else try {
            withContext(Dispatchers.IO) { readSubtitles(context, Uri.parse(uri)) }.also {
                if (it.isEmpty()) Toast.makeText(context, R.string.subtitle_invalid, Toast.LENGTH_LONG).show()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Toast.makeText(context, R.string.subtitle_invalid, Toast.LENGTH_LONG).show()
            emptyList()
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            subtitleUri = uri.toString()
            subtitleEnabled = true
        }
    }
    LaunchedEffect(fontSize, fontColor, backgroundEnabled, backgroundOpacity) {
        prefs.edit().putFloat("size", fontSize).putInt("font_color", fontColor)
            .putBoolean("background", backgroundEnabled).putFloat("opacity", backgroundOpacity).apply()
    }
    DisposableEffect(activity) {
        val window = activity?.window
        val original = window?.attributes?.screenBrightness ?: -1f
        onDispose {
            if (window != null) {
                val attributes = window.attributes
                attributes.screenBrightness = original
                window.attributes = attributes
            }
        }
    }
    DisposableEffect(activity, immersive) {
        val window = activity?.window
        if (window != null && immersive) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (window != null && immersive) WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
        }
    }
    DisposableEffect(player, lifecycle) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onTracksChanged(tracks: Tracks) {
                val videoGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
                if (videoGroups.isNotEmpty() && videoGroups.none { group ->
                        (0 until group.length).any { group.isTrackSupported(it) }
                    }) {
                    failure = context.getString(R.string.video_track_unsupported)
                    controls = true
                }
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) { playWhenReady = false; controls = true }
            }
            override fun onPlayerError(error: PlaybackException) {
                failure = context.getString(R.string.video_codec_error, error.errorCodeName)
                controls = true
            }
        }
        player.addListener(listener)
        player.setMediaItem(MediaItem.fromUri(source), position)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> { player.prepare(); player.playWhenReady = playWhenReady }
                Lifecycle.Event.ON_STOP -> {
                    position = player.currentPosition.coerceAtLeast(0)
                    playWhenReady = player.playWhenReady && player.playbackState != Player.STATE_ENDED
                    player.pause()
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); player.removeListener(listener); player.release() }
    }
    LaunchedEffect(player) {
        while (isActive) {
            duration = player.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: 0
            if (!seeking) position = player.currentPosition.coerceAtLeast(0)
            delay(200)
        }
    }
    LaunchedEffect(subtitleEnabled, subtitleUri, player) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !subtitleEnabled || subtitleUri != null).build()
    }
    LaunchedEffect(controls, playing, interaction, showSubtitles, seeking) {
        if (controls && playing && !showSubtitles && !seeking) { delay(4000); controls = false }
    }
    LaunchedEffect(hud, interaction) { if (hud != null) { delay(1100); hud = null } }
    val cue = if (subtitleEnabled) SubtitleParser.at(cues, position - offsetMs) else null
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                (android.view.LayoutInflater.from(ctx).inflate(R.layout.video_player_surface, null) as PlayerView)
                    .apply { this.player = player }
            },
            modifier = Modifier.fillMaxSize(),
            update = { view ->
                view.subtitleView?.apply {
                    setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, fontSize)
                    setStyle(CaptionStyleCompat(fontColor,
                        if (backgroundEnabled) Color.Black.copy(alpha = backgroundOpacity).toArgb() else android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                        android.graphics.Color.BLACK, null))
                }
            }
        )
        Box(Modifier.fillMaxSize()
            .pointerInput(locked) { detectTapGestures { controls = !controls; interaction++ } }
            .pointerInput(locked, activity, audio) {
                var dx = 0f
                var dy = 0f
                var axis = 0
                var left = false
                var level = 0f
                var seekTarget = 0L
                detectDragGestures(
                    onDragStart = { point ->
                        dx = 0f; dy = 0f; axis = 0
                        left = point.x < size.width / 2
                        level = if (left) brightness else audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() /
                            audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        seekTarget = player.currentPosition.coerceAtLeast(0)
                    },
                    onDragCancel = { seeking = false },
                    onDragEnd = {
                        if (axis == 1 && !locked && duration > 0) player.seekTo(seekTarget)
                        seeking = false
                        interaction++
                    },
                    onDrag = { change, amount ->
                        if (!locked) {
                            change.consume()
                            dx += amount.x; dy += amount.y
                            if (axis == 0 && maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) > 8f) {
                                axis = if (kotlin.math.abs(dx) > kotlin.math.abs(dy)) 1 else 2
                            }
                            if (axis == 1 && duration > 0) {
                                seeking = true
                                seekTarget = (player.currentPosition + dx / size.width.coerceAtLeast(1) * 120000).toLong().coerceIn(0, duration)
                                position = seekTarget
                                hud = formatPlaybackTime(seekTarget)
                            } else if (axis == 2) {
                                level = (level - amount.y / size.height.coerceAtLeast(1)).coerceIn(if (left) 0.01f else 0f, 1f)
                                if (left) {
                                    brightness = level
                                    activity?.window?.let { window ->
                                        val attributes = window.attributes
                                        attributes.screenBrightness = level
                                        window.attributes = attributes
                                    }
                                    hud = context.getString(R.string.brightness_percent, (level * 100).toInt())
                                } else {
                                    val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                    val volume = (level * max + 0.5f).toInt()
                                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0)
                                    hud = context.getString(R.string.volume_percent, volume * 100 / max)
                                }
                            }
                            interaction++
                        }
                    }
                )
            })
        if (cue != null) {
            val subtitleModifier = Modifier.align(Alignment.BottomCenter)
                .padding(start = 16.dp, end = 16.dp, bottom = if (controls) 108.dp else 32.dp)
            Text(cue, subtitleModifier
                .background(if (backgroundEnabled) Color.Black.copy(alpha = backgroundOpacity) else Color.Transparent, RoundedCornerShape(4.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
                color = Color(fontColor), fontSize = fontSize.sp, textAlign = TextAlign.Center,
                style = LocalTextStyle.current.copy(shadow = androidx.compose.ui.graphics.Shadow(Color.Black, blurRadius = 3f)))
        }
        if (controls) {
            Row(
                Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .75f), Color.Transparent)))
                    .statusBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back), tint = Color.White) }
                Text(title ?: stringResource(R.string.videos), Modifier.weight(1f), color = Color.White, maxLines = 1)
                if (!locked) {
                    IconButton(onClick = { showSubtitles = true; interaction++ }) {
                        Icon(Icons.Outlined.ClosedCaption, stringResource(R.string.subtitles), tint = Color.White)
                    }
                }
            }
            if (!locked) {
                Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { player.seekTo((player.currentPosition - 10000).coerceAtLeast(0)); interaction++ }) {
                        Icon(Icons.Outlined.FastRewind, stringResource(R.string.seek_backward), tint = Color.White)
                    }
                    IconButton(onClick = {
                        if (player.isPlaying) player.pause() else {
                            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                            player.play()
                        }
                        interaction++
                    }, modifier = Modifier.size(72.dp).background(Color.Black.copy(alpha = .55f), RoundedCornerShape(36.dp))) {
                        Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                            stringResource(if (playing) R.string.video_pause else R.string.video_play), tint = Color.White, modifier = Modifier.size(40.dp))
                    }
                    IconButton(onClick = { player.seekTo((player.currentPosition + 10000).coerceAtMost(duration)); interaction++ }) {
                        Icon(Icons.Outlined.FastForward, stringResource(R.string.seek_forward), tint = Color.White)
                    }
                }
            }
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .8f))))
                    .navigationBarsPadding().padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                if (!locked) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(formatPlaybackTime(position), color = Color.White, fontSize = 12.sp)
                        Slider(
                            value = position.toFloat().coerceIn(0f, duration.coerceAtLeast(1).toFloat()),
                            onValueChange = { seeking = true; position = it.toLong(); interaction++ },
                            onValueChangeFinished = { player.seekTo(position); seeking = false; interaction++ },
                            valueRange = 0f..duration.coerceAtLeast(1).toFloat(), enabled = duration > 0,
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                        )
                        Text(formatPlaybackTime(duration), color = Color.White, fontSize = 12.sp)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    IconButton(onClick = { locked = !locked; interaction++ }) {
                        Icon(if (locked) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                            stringResource(if (locked) R.string.unlock_controls else R.string.lock_controls), tint = Color.White)
                    }
                    if (!locked) IconButton(onClick = { immersive = !immersive; interaction++ }) {
                        Icon(if (immersive) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                            stringResource(R.string.fullscreen), tint = Color.White)
                    }
                }
            }
        }
        if (hud != null) Text(hud!!, Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = .75f), RoundedCornerShape(8.dp)).padding(12.dp), color = Color.White)
        if (failure != null) Text(failure!!, Modifier.align(Alignment.Center).background(Color.Black).padding(16.dp), color = Color.White)
    }
    if (showSubtitles) {
        SubtitleSettingsDialog(
            enabled = subtitleEnabled, onEnabled = { subtitleEnabled = it },
            onAdd = { picker.launch(arrayOf("text/*", "application/x-subrip", "application/octet-stream")) },
            fontSize = fontSize, onSize = { fontSize = it }, fontColor = Color(fontColor), onColor = { fontColor = it.toArgb() },
            background = backgroundEnabled, onBackground = { backgroundEnabled = it },
            opacity = backgroundOpacity, onOpacity = { backgroundOpacity = it },
            offset = offsetMs, onOffset = { offsetMs = it },
            onDismiss = { showSubtitles = false; interaction++ }
        )
    }
}

private fun formatPlaybackTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
    else "%02d:%02d".format(seconds / 60, seconds % 60)
}
