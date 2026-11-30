package com.tacmed.ai.notifications

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.tacmed.ai.TacMedApplication
import kotlinx.coroutines.flow.first

/**
 * Offline WorkManager worker that delivers a scheduled medical reminder notification
 * and reschedules the next daily occurrence if [repeatDaily] is enabled.
 */
class ReminderWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val reminderId = inputData.getLong(KEY_REMINDER_ID, -1L)
        if (reminderId <= 0L) return Result.failure()

        val app = applicationContext as? TacMedApplication ?: return Result.failure()
        val container = app.container

        val prefs = container.userPreferencesRepository.preferencesFlow.first()
        val reminder = container.repository.getReminderById(reminderId) ?: return Result.success()

        if (!reminder.isEnabled) {
            return Result.success()
        }

        if (prefs.notificationsEnabled) {
            NotificationHelper.showReminderNotification(
                context = applicationContext,
                reminderId = reminder.id,
                titleUk = reminder.title,
                dosageNoteUk = reminder.dosageNote,
                formattedTime = reminder.formattedTime()
            )
        }

        if (reminder.repeatDaily) {
            container.reminderScheduler.scheduleReminder(reminder, forceNextDay = true)
        } else {
            container.repository.setReminderEnabled(reminder.id, false)
        }

        return Result.success()
    }

    companion object {
        const val KEY_REMINDER_ID = "reminder_id"
    }
}
