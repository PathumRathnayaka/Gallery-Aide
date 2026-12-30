package com.example.offlinegallery.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class IndexingNotificationReceiver : BroadcastReceiver() {
    @Inject lateinit var scheduler: PhotoIndexingScheduler

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_PAUSE) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                scheduler.pauseIndexingAndWait()
            } catch (e: Exception) {
                Log.e("IndexingNotification", "Could not pause indexing", e)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_PAUSE = "com.example.offlinegallery.PAUSE_INDEXING"
    }
}
