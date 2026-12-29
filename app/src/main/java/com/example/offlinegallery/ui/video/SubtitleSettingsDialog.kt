package com.example.offlinegallery.ui.video

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.offlinegallery.R

@Composable
internal fun SubtitleSettingsDialog(
    enabled: Boolean, onEnabled: (Boolean) -> Unit, onAdd: () -> Unit,
    fontSize: Float, onSize: (Float) -> Unit, fontColor: Color, onColor: (Color) -> Unit,
    background: Boolean, onBackground: (Boolean) -> Unit, opacity: Float, onOpacity: (Float) -> Unit,
    offset: Int, onOffset: (Int) -> Unit, onDismiss: () -> Unit
) {
    val hsv = remember {
        FloatArray(3).also { android.graphics.Color.colorToHSV(fontColor.toArgb(), it) }
    }
    var hue by remember { mutableFloatStateOf(hsv[0]) }
    var saturation by remember { mutableFloatStateOf(hsv[1]) }
    var value by remember { mutableFloatStateOf(hsv[2]) }
    fun updateColor() = onColor(Color.hsv(hue.coerceIn(0f, 360f), saturation, value))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.subtitles)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onAdd) { Text(stringResource(R.string.add_subtitle)) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.enable_subtitles), Modifier.weight(1f))
                    Switch(enabled, onEnabled)
                }
                Text(stringResource(R.string.subtitle_size, fontSize.toInt()))
                Slider(fontSize, onSize, valueRange = 12f..48f)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.subtitle_background), Modifier.weight(1f))
                    Switch(background, onBackground)
                }
                if (background) {
                    Text(stringResource(R.string.subtitle_opacity, (opacity * 100).toInt()))
                    Slider(opacity, onOpacity, valueRange = 0f..1f)
                }
                Text(stringResource(R.string.subtitle_color))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(Color.White, Color.Yellow, Color.Cyan, Color.Green, Color.Red, Color.Magenta).forEach { color ->
                        Box(Modifier.size(30.dp).background(color, CircleShape).border(1.dp, Color.Gray, CircleShape)
                            .clickable {
                                val components = FloatArray(3)
                                android.graphics.Color.colorToHSV(color.toArgb(), components)
                                hue = components[0]; saturation = components[1]; value = components[2]
                                onColor(color)
                            })
                    }
                }
                Box(Modifier.fillMaxWidth().height(28.dp).background(fontColor))
                Text(stringResource(R.string.color_hue))
                Slider(hue, { hue = it; updateColor() }, valueRange = 0f..360f)
                Text(stringResource(R.string.color_saturation))
                Slider(saturation, { saturation = it; updateColor() })
                Text(stringResource(R.string.color_brightness))
                Slider(value, { value = it; updateColor() })
                Text(stringResource(R.string.subtitle_delay, offset))
                Slider(offset.toFloat(), { onOffset(it.toInt()) }, valueRange = -10000f..10000f)
                TextButton(onClick = { onOffset(0) }) { Text(stringResource(R.string.reset_timing)) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.save)) } }
    )
}
