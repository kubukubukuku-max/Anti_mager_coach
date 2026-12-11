package com.example

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.example.data.WorkoutRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * Receives internal AlarmManager triggers for daily reminders (`exported="false"` in AndroidManifest).
 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val appContext = context.applicationContext
        val pendingResult = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val repository = WorkoutRepository(appContext)
                val profile = repository.getAthleteProfileOnce()
                val copy = NotificationHelper.resolveDailyReminderCopy(profile)
                NotificationHelper.showWorkoutNotification(
                    context = appContext,
                    title = copy.title,
                    body = copy.body
                )
            } catch (_: Exception) {
                NotificationHelper.showWorkoutNotification(appContext)
            } finally {
                pendingResult.finish()
            }
        }
    }
}

/**
 * Restores scheduled daily reminders after device reboot or app update without ever posting notifications
 * on unrecognized actions.
 */
class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action
        if (!isSupportedBootAction(action)) return

        val appContext = context.applicationContext
        val pendingResult = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val repository = WorkoutRepository(appContext)
                val settings = repository.reminderSettingsFlow.first()
                if (settings.enabled) {
                    ReminderScheduler(appContext).scheduleDailyReminder(
                        hour = settings.hour,
                        minute = settings.minute
                    )
                }
            } catch (_: Exception) {
                // Non-fatal: reminder will still be rescheduled on next app launch
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        fun isSupportedBootAction(action: String?): Boolean {
            return action == Intent.ACTION_BOOT_COMPLETED ||
                action == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
                action == Intent.ACTION_MY_PACKAGE_REPLACED
        }
    }
}

/**
 * Handles daily AlarmManager scheduling and 5-second test notification dispatch.
 */
class ReminderScheduler(private val context: Context) {

    private val appContext = context.applicationContext

    fun scheduleDailyReminder(hour: Int, minute: Int) {
        NotificationHelper.createNotificationChannel(appContext)
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            ?: return

        val pendingIntent = buildReminderPendingIntent()
        alarmManager.cancel(pendingIntent)

        val calendar = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }

        alarmManager.setInexactRepeating(
            AlarmManager.RTC_WAKEUP,
            calendar.timeInMillis,
            AlarmManager.INTERVAL_DAY,
            pendingIntent
        )
    }

    fun cancelDailyReminder() {
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            ?: return
        val pendingIntent = buildReminderPendingIntent()
        alarmManager.cancel(pendingIntent)
        pendingIntent.cancel()
    }

    /**
     * Triggers a test notification in 5 seconds using the Main Looper Handler and shows a Toast.
     */
    fun triggerTestNotificationIn5Seconds() {
        NotificationHelper.createNotificationChannel(appContext)
        Toast.makeText(
            appContext,
            "Notif tes akan muncul dalam 5 detik...",
            Toast.LENGTH_SHORT
        ).show()

        Handler(Looper.getMainLooper()).postDelayed(
            {
                NotificationHelper.showWorkoutNotification(appContext)
            },
            TEST_DELAY_MS
        )
    }

    private fun buildReminderPendingIntent(): PendingIntent {
        val intent = Intent(appContext, ReminderReceiver::class.java)
        return PendingIntent.getBroadcast(
            appContext,
            DAILY_REMINDER_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        private const val DAILY_REMINDER_REQUEST_CODE = 3031
        private const val TEST_DELAY_MS = 5_000L
    }
}
