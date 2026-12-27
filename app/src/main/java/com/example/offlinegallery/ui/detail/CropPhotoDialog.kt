package com.example.offlinegallery.ui.detail

import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.offlinegallery.R
import com.example.offlinegallery.domain.model.PhotoItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CropPhotoDialog(photo: PhotoItem, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val source = remember(photo.contentUri) { Uri.parse(photo.contentUri) }
    var bitmap by remember(source) { mutableStateOf<Bitmap?>(null) }
    var bounds by remember(source) { mutableStateOf(CropBounds()) }
    var error by remember(source) { mutableStateOf<String?>(null) }
    var saving by remember(source) { mutableStateOf(false) }
    var pendingBounds by remember(source) { mutableStateOf(CropBounds()) }

    LaunchedEffect(source) {
        try {
            bitmap = withContext(Dispatchers.IO) { PhotoCropStore.preview(context, source) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: context.getString(R.string.crop_load_failed)
        }
    }

    fun save(destination: Uri?, selection: CropBounds) {
        saving = true
        error = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) { PhotoCropStore.save(context, source, selection, destination) }
                Toast.makeText(context, R.string.crop_saved, Toast.LENGTH_SHORT).show()
                onSaved()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: context.getString(R.string.crop_save_failed)
            } finally {
                saving = false
            }
        }
    }

    val createDocument = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/jpeg")) { uri ->
        if (uri != null) save(uri, pendingBounds)
    }

    Dialog(
        onDismissRequest = { if (!saving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(R.string.crop_photo)) },
                    navigationIcon = {
                        TextButton(onClick = onDismiss, enabled = !saving) { Text(stringResource(R.string.cancel)) }
                    },
                    actions = {
                        TextButton(
                            enabled = bitmap != null && !saving,
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    save(null, bounds)
                                } else {
                                    pendingBounds = bounds
                                    createDocument.launch("Gallery_crop_${System.currentTimeMillis()}.jpg")
                                }
                            }
                        ) { Text(stringResource(R.string.crop_save_copy)) }
                    }
                )
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                val image = bitmap
                when {
                    saving -> CircularProgressIndicator()
                    image == null && error != null -> Text(error!!, Modifier.padding(16.dp))
                    image == null -> CircularProgressIndicator()
                    else -> CropCanvas(image, bounds) { bounds = it }
                }
                if (!saving && image != null && error != null) {
                    Text(error!!, Modifier.align(Alignment.BottomCenter).padding(16.dp))
                }
            }
        }
    }
}

private enum class CropHandle { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, MOVE }

@Composable
private fun CropCanvas(bitmap: Bitmap, bounds: CropBounds, onChange: (CropBounds) -> Unit) {
    val latestBounds by rememberUpdatedState(bounds)
    val latestChange by rememberUpdatedState(onChange)
    val handleRadius = with(LocalDensity.current) { 40.dp.toPx() }
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    Box(Modifier.fillMaxSize()) {
        Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        Canvas(
            Modifier.fillMaxSize().pointerInput(bitmap, handleRadius) {
                var handle: CropHandle? = null
                detectDragGestures(
                    onDragStart = { point ->
                        val area = fittedRect(size.width.toFloat(), size.height.toFloat(), bitmap.width, bitmap.height)
                        val b = latestBounds
                        val corners = listOf(
                            CropHandle.TOP_LEFT to Offset(area.left + b.left * area.width, area.top + b.top * area.height),
                            CropHandle.TOP_RIGHT to Offset(area.left + b.right * area.width, area.top + b.top * area.height),
                            CropHandle.BOTTOM_LEFT to Offset(area.left + b.left * area.width, area.top + b.bottom * area.height),
                            CropHandle.BOTTOM_RIGHT to Offset(area.left + b.right * area.width, area.top + b.bottom * area.height)
                        )
                        val nearest = corners.minByOrNull { (_, corner) -> (point - corner).getDistance() }
                        val selection = Rect(
                            area.left + b.left * area.width, area.top + b.top * area.height,
                            area.left + b.right * area.width, area.top + b.bottom * area.height
                        )
                        handle = if (nearest != null && (point - nearest.second).getDistance() <= handleRadius) {
                            nearest.first
                        } else if (selection.contains(point)) CropHandle.MOVE else null
                    },
                    onDragEnd = { handle = null },
                    onDragCancel = { handle = null },
                    onDrag = { change, amount ->
                        val active = handle
                        val area = fittedRect(size.width.toFloat(), size.height.toFloat(), bitmap.width, bitmap.height)
                        if (active != null && area.width > 0 && area.height > 0) {
                            change.consume()
                            latestChange(latestBounds.adjust(active, amount.x / area.width, amount.y / area.height))
                        }
                    }
                )
            }
        ) {
            val area = fittedRect(size.width, size.height, bitmap.width, bitmap.height)
            val selection = Rect(
                area.left + bounds.left * area.width, area.top + bounds.top * area.height,
                area.left + bounds.right * area.width, area.top + bounds.bottom * area.height
            )
            val shade = Color.Black.copy(alpha = 0.55f)
            drawRect(shade, Offset(area.left, area.top), Size(area.width, (selection.top - area.top).coerceAtLeast(0f)))
            drawRect(shade, Offset(area.left, selection.bottom), Size(area.width, (area.bottom - selection.bottom).coerceAtLeast(0f)))
            drawRect(shade, Offset(area.left, selection.top), Size((selection.left - area.left).coerceAtLeast(0f), selection.height))
            drawRect(shade, Offset(selection.right, selection.top), Size((area.right - selection.right).coerceAtLeast(0f), selection.height))
            drawRect(Color.White, selection.topLeft, selection.size, style = Stroke(2.dp.toPx()))
            listOf(selection.topLeft, selection.topRight, selection.bottomLeft, selection.bottomRight).forEach {
                drawCircle(Color.White, 6.dp.toPx(), it)
            }
        }
    }
}

private fun fittedRect(width: Float, height: Float, imageWidth: Int, imageHeight: Int): Rect {
    if (width <= 0 || height <= 0) return Rect.Zero
    val scale = minOf(width / imageWidth, height / imageHeight)
    val w = imageWidth * scale
    val h = imageHeight * scale
    return Rect((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
}

private fun CropBounds.adjust(handle: CropHandle, dx: Float, dy: Float): CropBounds {
    val minSize = 0.08f
    if (handle == CropHandle.MOVE) {
        val x = dx.coerceIn(-left, 1f - right)
        val y = dy.coerceIn(-top, 1f - bottom)
        return CropBounds(left + x, top + y, right + x, bottom + y)
    }
    val moveLeft = handle == CropHandle.TOP_LEFT || handle == CropHandle.BOTTOM_LEFT
    val moveTop = handle == CropHandle.TOP_LEFT || handle == CropHandle.TOP_RIGHT
    return CropBounds(
        if (moveLeft) (left + dx).coerceIn(0f, right - minSize) else left,
        if (moveTop) (top + dy).coerceIn(0f, bottom - minSize) else top,
        if (!moveLeft) (right + dx).coerceIn(left + minSize, 1f) else right,
        if (!moveTop) (bottom + dy).coerceIn(top + minSize, 1f) else bottom
    )
}
