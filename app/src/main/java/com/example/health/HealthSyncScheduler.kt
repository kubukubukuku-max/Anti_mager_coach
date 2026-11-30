package com.example.health

import android.content.Context
import android.util.Log
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * Schedules the 6-hour periodic [HealthSyncWorker] safely via WorkManager.
 */
object HealthSyncScheduler {

    const val UNIQUE_PERIODIC_WORK_NAME = "anti_mager_health_connect_periodic_sync"
    const val SYNC_INTERVAL_HOURS = 6L

    fun schedulePeriodicSync(context: Context) {
        try {
            val request = PeriodicWorkRequestBuilder<HealthSyncWorker>(
                SYNC_INTERVAL_HOURS,
                TimeUnit.HOURS
            ).build()

            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        } catch (e: Throwable) {
            Log.w("HealthSyncScheduler", "Failed to schedule periodic Health Connect sync", e)
        }
    }
}
