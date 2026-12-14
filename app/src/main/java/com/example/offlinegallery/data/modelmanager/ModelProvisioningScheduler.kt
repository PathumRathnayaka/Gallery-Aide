package com.example.offlinegallery.data.modelmanager

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Schedules, pauses, and observes the background model provisioning WorkManager job off the main thread. */
@Singleton
class ModelProvisioningScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val storageManager: ModelStorageManager
) {
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }

    fun observeWorkState(): Flow<WorkInfo.State?> = flow {
        emitAll(
            workManager.getWorkInfosForUniqueWorkFlow(ModelDownloadWorker.UNIQUE_WORK_NAME)
                .map { infos -> infos.firstOrNull()?.state }
        )
    }.flowOn(Dispatchers.IO)

    fun startOrResumeDownload(wifiOnly: Boolean) {
        ioScope.launch {
            val networkType = if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(networkType)
                .setRequiresStorageNotLow(true)
                .build()

            val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()

            workManager.enqueueUniqueWork(
                ModelDownloadWorker.UNIQUE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }

    fun pauseDownload() {
        ioScope.launch {
            workManager.cancelUniqueWork(ModelDownloadWorker.UNIQUE_WORK_NAME)
            storageManager.refreshSnapshot()
        }
    }
}
