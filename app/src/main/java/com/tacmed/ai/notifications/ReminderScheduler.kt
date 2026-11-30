package com.tacmed.ai.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.tacmed.ai.data.local.entity.ReminderCommandEntity
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * Schedules, updates, and cancels 100% offline routine medication reminders
 * using AlarmManager (exact wakeup when permitted) backed by WorkManager execution.
 */
class ReminderScheduler(
    private val context: Context
) {
    private val appContext: Context = context.applicationContext
    private val workManager: WorkManager by lazy { WorkManager.getInstance(appContext) }
    private val alarmManager: AlarmManager by lazy {
        appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    }

    /**
     * Schedules a single reminder command for its next wall-clock occurrence.
     */
    fun scheduleReminder(
        reminder: ReminderCommandEntity,
        forceNextDay: Boolean = false
    ) {
        if (!reminder.isEnabled || reminder.id <= 0L) {
            cancelReminder(reminder)
            return
        }

        val triggerEpochMs = computeNextTriggerEpochMs(
            hour = reminder.hour,
            minute = reminder.minute,
            forceNextDay = forceNextDay
        )
        val delayMs = (triggerEpochMs - System.currentTimeMillis()).coerceAtLeast(1_000L)

        // Cancel any stale trigger before arming the new schedule
        cancelAlarmOnly(reminder.id)
        workManager.cancelUniqueWork(uniqueWorkName(reminder.id))

        if (canUseExactAlarm()) {
            val pendingIntent = buildAlarmPendingIntent(reminder.id)
            try {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerEpochMs,
                    pendingIntent
                )
                return
            } catch (_: SecurityException) {
                // Fall through to WorkManager delay scheduling
            }
        }

        enqueueWorkRequest(reminder.id, delayMs)
    }

    /**
     * Enqueues immediate WorkManager delivery when triggered by [ReminderAlarmReceiver].
     */
    fun enqueueImmediateDelivery(reminderId: Long) {
        if (reminderId <= 0L) return
        val data = Data.Builder()
            .putLong(ReminderWorker.KEY_REMINDER_ID, reminderId)
            .build()

        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInputData(data)
            .addTag(WORK_TAG_ALL_REMINDERS)
            .build()

        workManager.enqueueUniqueWork(
            uniqueImmediateWorkName(reminderId),
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    /**
     * Cancels both WorkManager and AlarmManager schedules for a reminder.
     */
    fun cancelReminder(reminder: ReminderCommandEntity) {
        cancelReminderById(reminder.id)
    }

    fun cancelReminderById(reminderId: Long) {
        if (reminderId <= 0L) return
        cancelAlarmOnly(reminderId)
        workManager.cancelUniqueWork(uniqueWorkName(reminderId))
        workManager.cancelUniqueWork(uniqueImmediateWorkName(reminderId))
    }

    /**
     * Re-arms all enabled reminders (used on app startup, notification toggle, or device reboot).
     */
    fun syncReminders(reminders: List<ReminderCommandEntity>, notificationsEnabled: Boolean) {
        reminders.forEach { reminder ->
            if (notificationsEnabled && reminder.isEnabled) {
                scheduleReminder(reminder, forceNextDay = false)
            } else {
                cancelReminder(reminder)
            }
        }
    }

    private fun enqueueWorkRequest(reminderId: Long, delayMs: Long) {
        val data = Data.Builder()
            .putLong(ReminderWorker.KEY_REMINDER_ID, reminderId)
            .build()

        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setInputData(data)
            .addTag(WORK_TAG_ALL_REMINDERS)
            .build()

        workManager.enqueueUniqueWork(
            uniqueWorkName(reminderId),
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    private fun canUseExactAlarm(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    private fun cancelAlarmOnly(reminderId: Long) {
        val pendingIntent = buildAlarmPendingIntent(reminderId)
        alarmManager.cancel(pendingIntent)
        pendingIntent.cancel()
    }

    private fun buildAlarmPendingIntent(reminderId: Long): PendingIntent {
        val intent = Intent(appContext, ReminderAlarmReceiver::class.java).apply {
            action = ReminderAlarmReceiver.ACTION_TRIGGER_REMINDER
            putExtra(ReminderWorker.KEY_REMINDER_ID, reminderId)
        }
        return PendingIntent.getBroadcast(
            appContext,
            reminderId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun uniqueWorkName(reminderId: Long): String = "tacmed_reminder_$reminderId"
    private fun uniqueImmediateWorkName(reminderId: Long): String = "tacmed_reminder_now_$reminderId"

    companion object {
        const val WORK_TAG_ALL_REMINDERS = "tacmed_routine_reminders"

        /**
         * Pure helper computing the next epoch millisecond timestamp for [hour]:[minute].
         */
        fun computeNextTriggerEpochMs(
            hour: Int,
            minute: Int,
            now: ZonedDateTime = ZonedDateTime.now(),
            forceNextDay: Boolean = false
        ): Long {
            val safeHour = hour.coerceIn(0, 23)
            val safeMinute = minute.coerceIn(0, 59)
            var candidate = now
                .withHour(safeHour)
                .withMinute(safeMinute)
                .withSecond(0)
                .withNano(0)

            if (forceNextDay || !candidate.isAfter(now)) {
                candidate = candidate.plusDays(1)
            }
            val deltaMs = Duration.between(now, candidate).toMillis().coerceAtLeast(1_000L)
            return now.toInstant().toEpochMilli() + deltaMs
        }
    }
}
