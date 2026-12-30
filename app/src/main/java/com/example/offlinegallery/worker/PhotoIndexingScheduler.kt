package com.example.offlinegallery.worker

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkInfo
import com.example.offlinegallery.data.modelmanager.ModelStorageManager
import com.example.offlinegallery.data.preferences.UserPreferencesRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class IndexingWorkSnapshot(
    val state: WorkInfo.State? = null,
    val indexed: Int = 0,
    val total: Int = 0,
    val stage: String? = null,
    val error: String? = null
)

/**
 * Schedules battery-aware one-off and periodic background photo indexing jobs
 * respecting the user's pause and charging-only settings.
 */
@Singleton
class PhotoIndexingScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val storageManager: ModelStorageManager,
    private val preferencesRepository: UserPreferencesRepository
) {
    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun observeIndexingWork(): Flow<IndexingWorkSnapshot> =
        workManager.getWorkInfosForUniqueWorkFlow(PhotoIndexingWorker.UNIQUE_WORK_NAME)
            .map { infos ->
                val info = infos.firstOrNull { work ->
                    work.state == WorkInfo.State.RUNNING ||
                        work.state == WorkInfo.State.ENQUEUED ||
                        work.state == WorkInfo.State.BLOCKED
                } ?: infos.firstOrNull()
                if (info == null) return@map IndexingWorkSnapshot()
                IndexingWorkSnapshot(
                    state = info.state,
                    indexed = info.progress.getInt(PhotoIndexingWorker.KEY_PROGRESS_INDEXED, 0),
                    total = info.progress.getInt(PhotoIndexingWorker.KEY_PROGRESS_TOTAL, 0),
                    stage = info.progress.getString(PhotoIndexingWorker.KEY_PROGRESS_STAGE),
                    error = info.outputData.getString(PhotoIndexingWorker.KEY_ERROR)
                )
            }
            .flowOn(Dispatchers.IO)

    fun scheduleIfReady() {
        scope.launch {
            val prefs = preferencesRepository.getSnapshot()
            val modelsReady = storageManager.areAllModelsReady()
            if (prefs.indexingPaused) {
                Log.i(TAG, "Not scheduling indexing: paused=${prefs.indexingPaused}, modelsReady=$modelsReady")
                return@launch
            }
            Log.i(TAG, "Scheduling immediate indexing with requireCharging=${prefs.requireChargingForIndexing}")
            enqueueImmediate(prefs.requireChargingForIndexing)
            ensurePeriodicScheduled(prefs.requireChargingForIndexing)
        }
    }

    fun pauseIndexing() {
        scope.launch {
            pauseIndexingAndWait()
        }
    }

    suspend fun pauseIndexingAndWait() = withContext(Dispatchers.IO) {
        Log.i(TAG, "User requested indexing pause")
        preferencesRepository.setIndexingPaused(true)
        workManager.cancelUniqueWork(PhotoIndexingWorker.UNIQUE_WORK_NAME).result.get()
        workManager.cancelUniqueWork(PhotoIndexingWorker.PERIODIC_WORK_NAME).result.get()
        Unit
    }

    fun resumeIndexing() {
        scope.launch {
            Log.i(TAG, "User requested indexing resume")
            preferencesRepository.setIndexingPaused(false)
            val prefs = preferencesRepository.getSnapshot()
            enqueueImmediate(prefs.requireChargingForIndexing)
            ensurePeriodicScheduled(prefs.requireChargingForIndexing)
        }
    }

    fun updateChargingConstraint(requireCharging: Boolean) {
        scope.launch {
            Log.i(TAG, "Updating charging constraint to requireCharging=$requireCharging")
            preferencesRepository.setRequireChargingForIndexing(requireCharging)
            val prefs = preferencesRepository.getSnapshot()
            if (!prefs.indexingPaused) {
                // Replace the existing one-time request so the updated charging constraint takes effect.
                enqueueImmediate(requireCharging, policy = ExistingWorkPolicy.REPLACE)
                ensurePeriodicScheduled(requireCharging, policy = ExistingPeriodicWorkPolicy.UPDATE)
            }
        }
    }

    private fun enqueueImmediate(
        requireCharging: Boolean,
        policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP
    ) {
        val constraints = buildConstraints(requireCharging)
        val request = OneTimeWorkRequestBuilder<PhotoIndexingWorker>()
            .setConstraints(constraints)
            .build()
        workManager.enqueueUniqueWork(
            PhotoIndexingWorker.UNIQUE_WORK_NAME,
            policy,
            request
        )
    }

    private fun ensurePeriodicScheduled(
        requireCharging: Boolean,
        policy: ExistingPeriodicWorkPolicy = ExistingPeriodicWorkPolicy.KEEP
    ) {
        val constraints = buildConstraints(requireCharging)
        val periodic = PeriodicWorkRequestBuilder<PhotoIndexingWorker>(6, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        workManager.enqueueUniquePeriodicWork(
            PhotoIndexingWorker.PERIODIC_WORK_NAME,
            policy,
            periodic
        )
    }

    private fun buildConstraints(requireCharging: Boolean): Constraints =
        Constraints.Builder()
            .setRequiresBatteryNotLow(true)
            .setRequiresCharging(requireCharging)
            .build()

    private companion object {
        const val TAG = "PhotoIndexingScheduler"
    }
}
