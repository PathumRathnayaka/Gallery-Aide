package com.example.offlinegallery.ui.onboarding

import android.net.Uri
import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import android.text.format.Formatter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.offlinegallery.R
import com.example.offlinegallery.data.modelmanager.ArtifactStatus

private class LocalModelDocument : ActivityResultContract<Unit, Uri?>() {
    override fun createIntent(context: Context, input: Unit): Intent =
        Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*").putExtra(Intent.EXTRA_LOCAL_ONLY, true)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        intent?.data?.takeIf { resultCode == Activity.RESULT_OK && it.scheme == "content" }
}

@Composable
fun ModelSetupBanner(uiState: ModelSetupUiState, onOpenSetup: () -> Unit) {
    if (uiState.snapshot.allModelsReady) return
    Card(Modifier.fillMaxWidth().padding(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.model_setup_title), Modifier.weight(1f))
            TextButton(onClick = onOpenSetup) { Text(stringResource(R.string.model_setup_banner_action)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelSetupSheet(uiState: ModelSetupUiState, onDismiss: () -> Unit, viewModel: ModelSetupViewModel) {
    val context = LocalContext.current
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val importing by viewModel.importState.collectAsStateWithLifecycle()
    val error by viewModel.importError.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(LocalModelDocument()) { uri: Uri? ->
        val id = selectedId
        if (uri != null && id != null) viewModel.importModel(id, uri)
        selectedId = null
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.model_setup_title), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.model_setup_subtitle))
            Text(stringResource(R.string.model_storage_format,
                Formatter.formatShortFileSize(context, uiState.snapshot.freeStorageBytes),
                Formatter.formatShortFileSize(context, uiState.snapshot.requiredRemainingBytes)),
                style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.model_wifi_only), Modifier.weight(1f))
                Switch(checked = uiState.wifiOnlyDownload, onCheckedChange = viewModel::setWifiOnly)
            }
            uiState.snapshot.artifacts.forEach { artifact ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(artifact.spec.displayName, style = MaterialTheme.typography.bodyMedium)
                        if (artifact.status == ArtifactStatus.READY) Text(stringResource(R.string.model_setup_ready), style = MaterialTheme.typography.labelSmall)
                        else Text(Formatter.formatShortFileSize(context, artifact.totalBytes), style = MaterialTheme.typography.labelSmall)
                        if (artifact.status == ArtifactStatus.DOWNLOADING || artifact.status == ArtifactStatus.VERIFYING) {
                            LinearProgressIndicator(progress = { artifact.progress }, modifier = Modifier.fillMaxWidth())
                        }
                        artifact.errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall) }
                    }
                    if (importing == artifact.spec.id) CircularProgressIndicator(Modifier.size(24.dp))
                    else if (artifact.status != ArtifactStatus.READY) TextButton(enabled = importing == null && !uiState.isDownloading, onClick = {
                        selectedId = artifact.spec.id
                        picker.launch(Unit)
                    }) { Text(stringResource(R.string.import_model)) }
                }
            }
            if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error)
            if (!uiState.snapshot.hasSufficientStorage && !uiState.snapshot.allModelsReady) {
                Text(stringResource(R.string.model_storage_insufficient), color = MaterialTheme.colorScheme.error)
            }
            if (!uiState.snapshot.allModelsReady) {
                if (uiState.isDownloading) {
                    Button(onClick = viewModel::pauseDownload, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.model_download_pause))
                    }
                } else {
                    Button(onClick = viewModel::startOrResumeDownload, modifier = Modifier.fillMaxWidth(),
                        enabled = importing == null && uiState.snapshot.hasSufficientStorage) {
                        Text(stringResource(if (uiState.snapshot.artifacts.any { it.status == ArtifactStatus.PAUSED }) R.string.model_download_resume else R.string.model_download_start))
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
