package com.example.offlinegallery.ui.common

import android.app.Activity
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.example.offlinegallery.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Target photo descriptor passed to [rememberPhotoDeleteController]. */
data class DeleteTarget(
    val mediaStoreId: Long,
    val contentUri: String
)

/**
 * Reusable Compose helper that permanently deletes one or more device photos:
 * - Android 11+ (API 30+): uses the system [MediaStore.createDeleteRequest] confirmation sheet.
 * - Android 8–10 (API 26–29): shows an in-app confirmation dialog and deletes via ContentResolver.
 *
 * Calls [onDeleted] with the successfully removed `mediaStoreId`s so the caller can update Room & UI.
 */
@Composable
fun rememberPhotoDeleteController(
    onDeleted: (List<Long>) -> Unit
): (List<DeleteTarget>) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var pendingIds by rememberSaveable { mutableStateOf(longArrayOf()) }
    var legacyTargets by remember { mutableStateOf<List<DeleteTarget>?>(null) }

    val deleteRequestLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val ids = pendingIds.toList()
        pendingIds = longArrayOf()
        if (result.resultCode == Activity.RESULT_OK && ids.isNotEmpty()) {
            onDeleted(ids)
        }
    }

    legacyTargets?.let { targets ->
        AlertDialog(
            onDismissRequest = { legacyTargets = null },
            title = { Text(text = stringResource(R.string.delete_confirm_title)) },
            text = { Text(text = stringResource(R.string.delete_confirm_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        legacyTargets = null
                        scope.launch {
                            val deletedIds = withContext(Dispatchers.IO) {
                                targets.mapNotNull { target ->
                                    val deleted = runCatching {
                                        context.contentResolver.delete(
                                            Uri.parse(target.contentUri),
                                            null,
                                            null
                                        )
                                    }.getOrDefault(0)
                                    target.mediaStoreId.takeIf { deleted > 0 }
                                }
                            }
                            if (deletedIds.isNotEmpty()) {
                                onDeleted(deletedIds)
                            } else {
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.delete_failed),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                ) {
                    Text(text = stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { legacyTargets = null }) {
                    Text(text = stringResource(R.string.cancel))
                }
            }
        )
    }

    return remember(context, deleteRequestLauncher) {
        { targets: List<DeleteTarget> ->
            if (targets.isNotEmpty()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val uris = targets.map { Uri.parse(it.contentUri) }
                    pendingIds = targets.map { it.mediaStoreId }.toLongArray()
                    runCatching {
                        val pendingIntent = MediaStore.createDeleteRequest(
                            context.contentResolver,
                            uris
                        )
                        deleteRequestLauncher.launch(
                            IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                        )
                    }.onFailure {
                        pendingIds = longArrayOf()
                        Toast.makeText(
                            context,
                            context.getString(R.string.delete_failed),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                } else {
                    legacyTargets = targets
                }
            }
        }
    }
}
