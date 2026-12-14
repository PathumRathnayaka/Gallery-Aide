package com.example.offlinegallery.ui.onboarding

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.work.WorkInfo
import com.example.offlinegallery.R
import com.example.offlinegallery.data.modelmanager.ArtifactStatus
import com.example.offlinegallery.data.modelmanager.ModelArtifactState

/** Compact banner shown inside the gallery while local AI models are not yet provisioned. */
@Composable
fun ModelSetupBanner(
    uiState: ModelSetupUiState,
    onOpenSetup: () -> Unit,
    onStartOrResume: () -> Unit,
    onPause: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (uiState.snapshot.allModelsReady) return

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .clickable(onClick = onOpenSetup),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        )
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CloudDownload,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.model_setup_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = if (uiState.workState == WorkInfo.State.ENQUEUED && uiState.wifiOnlyDownload) {
                                "Waiting for Wi-Fi…"
                            } else {
                                stringResource(R.string.model_setup_subtitle)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
                TextButton(
                    onClick = {
                        if (uiState.isDownloading) onPause() else onStartOrResume()
                    }
                ) {
                    Text(
                        text = if (uiState.isDownloading) {
                            stringResource(R.string.model_download_pause)
                        } else {
                            stringResource(R.string.model_setup_banner_action)
                        }
                    )
                }
            }

            if (uiState.isDownloading || uiState.overallProgress > 0f) {
                LinearProgressIndicator(
                    progress = { uiState.overallProgress },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

/** Detailed bottom sheet for managing model downloads, Wi-Fi constraints, and SHA-256 readiness. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelSetupSheet(
    uiState: ModelSetupUiState,
    onWifiOnlyChanged: (Boolean) -> Unit,
    onStartOrResume: () -> Unit,
    onPause: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val freeText = Formatter.formatShortFileSize(context, uiState.snapshot.freeStorageBytes)
    val needText = Formatter.formatShortFileSize(context, uiState.snapshot.requiredRemainingBytes)

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.model_setup_title),
                style = MaterialTheme.typography.headlineSmall
            )
            Text(
                text = stringResource(R.string.model_setup_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(
                text = stringResource(R.string.model_storage_format, freeText, needText),
                style = MaterialTheme.typography.labelMedium,
                color = if (uiState.snapshot.hasSufficientStorage) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.error
                }
            )

            if (!uiState.snapshot.hasSufficientStorage && !uiState.snapshot.allModelsReady) {
                Text(
                    text = stringResource(R.string.model_storage_insufficient),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.model_wifi_only),
                    style = MaterialTheme.typography.bodyMedium
                )
                Switch(
                    checked = uiState.wifiOnlyDownload,
                    onCheckedChange = onWifiOnlyChanged
                )
            }

            uiState.snapshot.artifacts.forEach { artifact ->
                ArtifactProgressRow(artifact = artifact)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when {
                    uiState.snapshot.allModelsReady -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = stringResource(R.string.model_setup_ready),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    uiState.isDownloading -> {
                        OutlinedButton(
                            onClick = onPause,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(text = stringResource(R.string.model_download_pause))
                        }
                    }
                    else -> {
                        val hasPartialOrError = uiState.snapshot.artifacts.any {
                            it.status == ArtifactStatus.PAUSED || it.status == ArtifactStatus.ERROR
                        }
                        val labelRes = when {
                            uiState.snapshot.artifacts.any { it.status == ArtifactStatus.ERROR } ->
                                R.string.model_download_retry
                            hasPartialOrError ->
                                R.string.model_download_resume
                            else ->
                                R.string.model_download_start
                        }
                        Button(
                            onClick = onStartOrResume,
                            enabled = uiState.snapshot.hasSufficientStorage,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(text = stringResource(labelRes))
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ArtifactProgressRow(artifact: ModelArtifactState) {
    val context = LocalContext.current
    val downloadedLabel = Formatter.formatShortFileSize(context, artifact.downloadedBytes)
    val totalLabel = Formatter.formatShortFileSize(context, artifact.totalBytes)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = artifact.spec.displayName,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            when (artifact.status) {
                ArtifactStatus.READY -> Icon(
                    imageVector = Icons.Outlined.CheckCircle,
                    contentDescription = "Ready",
                    tint = MaterialTheme.colorScheme.primary
                )
                ArtifactStatus.ERROR -> Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = "Error",
                    tint = MaterialTheme.colorScheme.error
                )
                else -> Text(
                    text = when (artifact.status) {
                        ArtifactStatus.VERIFYING -> "Verifying SHA-256…"
                        ArtifactStatus.DOWNLOADING -> "$downloadedLabel / $totalLabel"
                        ArtifactStatus.PAUSED -> "Paused ($downloadedLabel / $totalLabel)"
                        ArtifactStatus.NOT_DOWNLOADED -> totalLabel
                        else -> ""
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (artifact.status == ArtifactStatus.DOWNLOADING ||
            artifact.status == ArtifactStatus.PAUSED ||
            artifact.status == ArtifactStatus.VERIFYING
        ) {
            LinearProgressIndicator(
                progress = { artifact.progress },
                modifier = Modifier.fillMaxWidth()
            )
        }
        artifact.errorMessage?.let { err ->
            Text(
                text = err,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}
