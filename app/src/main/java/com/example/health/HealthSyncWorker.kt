package com.example.health

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.data.WorkoutRepository

/**
 * Periodic WorkManager worker (every 6 hours) that automatically pulls new workouts from
 * Google Health Connect into the local Room database without manual user action.
 */
class HealthSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val manager = HealthConnectManager(applicationContext)
        if (manager.checkAvailability() != HealthConnectAvailability.AVAILABLE) {
            return Result.success()
        }

        if (!manager.hasAllPermissions()) {
            return Result.success()
        }

        return try {
            val repository = WorkoutRepository(applicationContext)
            val metadata = repository.getHealthSyncMetadata()
            val syncResult = manager.syncWorkoutsIncrementalOrFull(
                lastSyncMillis = metadata.lastSyncMillis,
                fullHistoryCompleted = metadata.fullHistoryCompleted,
                changesToken = metadata.changesToken
            )

            syncResult.fold(
                onSuccess = { outcome ->
                    if (outcome.sessions.isNotEmpty()) {
                        repository.upsertSyncedSessions(outcome.sessions)
                    }
                    repository.updateHealthSyncMetadata(
                        lastSyncMillis = outcome.syncedAtMillis,
                        fullHistoryCompleted = outcome.didFullHistorySync,
                        changesToken = outcome.newChangesToken
                    )
                    Result.success()
                },
                onFailure = { error ->
                    if (error is SecurityException) {
                        // Background read permission not granted on Android 15+; wait until foreground resume
                        Log.d(TAG, "Health Connect background read skipped (permission not granted)")
                        Result.success()
                    } else {
                        Log.w(TAG, "HealthSyncWorker transient failure", error)
                        if (runAttemptCount < 3) Result.retry() else Result.success()
                    }
                }
            )
        } catch (e: Throwable) {
            Log.w(TAG, "HealthSyncWorker unexpected error", e)
            if (runAttemptCount < 2) Result.retry() else Result.success()
        }
    }

    companion object {
        private const val TAG = "HealthSyncWorker"
    }
}
