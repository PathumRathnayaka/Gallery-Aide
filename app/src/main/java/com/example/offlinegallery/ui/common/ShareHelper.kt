package com.example.offlinegallery.ui.common

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.example.offlinegallery.R

/**
 * Launches the Android system Sharesheet (`ACTION_SEND` or `ACTION_SEND_MULTIPLE`)
 * for sharing one or more local gallery photos to social media and messaging apps.
 */
object ShareHelper {

    fun sharePhotos(context: Context, contentUris: List<String>) {
        val uris = contentUris
            .asSequence()
            .filter { it.isNotBlank() }
            .map { Uri.parse(it) }
            .toList()

        if (uris.isEmpty()) return

        val clipData = ClipData.newRawUri(null, uris.first()).apply {
            for (i in 1 until uris.size) {
                addItem(ClipData.Item(uris[i]))
            }
        }

        val sendIntent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = "image/*"
                putExtra(Intent.EXTRA_STREAM, uris.first())
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "image/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            }
        }.apply {
            this.clipData = clipData
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val chooser = Intent.createChooser(
            sendIntent,
            context.getString(R.string.share_photos_chooser)
        )
        runCatching {
            context.startActivity(chooser)
        }.onFailure {
            Toast.makeText(context, "No app available to share photos.", Toast.LENGTH_SHORT).show()
        }
    }
}
