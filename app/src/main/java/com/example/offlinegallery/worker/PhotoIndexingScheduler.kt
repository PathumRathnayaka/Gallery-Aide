package com.example.offlinegallery.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.offlinegallery.data.modelmanager.ModelStorageManager
import com.example.offlinegallery.data.preferences.UserPreferencesRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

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

    fun scheduleIfReady() {
        scope.launch {
            val prefs = preferencesRepository.getSnapshot()
            if (prefs.indexingPaused || !storageManager.areAllModelsReady()) return@launch
            enqueueImmediate(prefs.requireChargingForIndexing)
            ensurePeriodicScheduled(prefs.requireChargingForIndexing)
        }
    }

    fun pauseIndexing() {
        scope.launch {
            preferencesRepository.setIndexingPaused(true)
            workManager.cancelUniqueWork(PhotoIndexingWorker.UNIQUE_WORK_NAME)
        }
    }

    fun resumeIndexing() {
        scope.launch {
            preferencesRepository.setIndexingPaused(false)
            val prefs = preferencesRepository.getSnapshot()
            if (storageManager.areAllModelsReady()) {
                enqueueImmediate(prefs.requireChargingForIndexing)
                ensurePeriodicScheduled(prefs.requireChargingForIndexing)
            }
        }
    }

    fun updateChargingConstraint(requireCharging: Boolean) {
        scope.launch {
            preferencesRepository.setRequireChargingForIndexing(requireCharging)
            val prefs = preferencesRepository.getSnapshot()
            if (!prefs.indexingPaused && storageManager.areAllModelsReady()) {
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
}
