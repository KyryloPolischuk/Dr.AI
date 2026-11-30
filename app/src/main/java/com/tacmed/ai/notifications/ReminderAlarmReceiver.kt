package com.tacmed.ai.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.tacmed.ai.TacMedApplication

/**
 * Receives exact AlarmManager triggers and hands off execution to [ReminderWorker] via [ReminderScheduler].
 */
class ReminderAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_TRIGGER_REMINDER) return
        val reminderId = intent.getLongExtra(ReminderWorker.KEY_REMINDER_ID, -1L)
        if (reminderId <= 0L) return

        val app = context.applicationContext as? TacMedApplication
        val scheduler = app?.container?.reminderScheduler ?: ReminderScheduler(context.applicationContext)
        scheduler.enqueueImmediateDelivery(reminderId)
    }

    companion object {
        const val ACTION_TRIGGER_REMINDER = "com.tacmed.ai.action.TRIGGER_REMINDER"
    }
}
