package com.tacmed.ai.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.tacmed.ai.TacMedApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Re-arms all enabled offline routine medication reminders after device reboot or timezone/clock changes.
 */
class BootCompletedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (
            action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_TIME_CHANGED &&
            action != Intent.ACTION_TIMEZONE_CHANGED
        ) {
            return
        }

        val app = context.applicationContext as? TacMedApplication ?: return
        val pendingResult = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        scope.launch {
            try {
                val prefs = app.container.userPreferencesRepository.preferencesFlow.first()
                val enabledReminders = app.container.repository.getEnabledReminders()
                app.container.reminderScheduler.syncReminders(
                    reminders = enabledReminders,
                    notificationsEnabled = prefs.notificationsEnabled
                )
            } finally {
                pendingResult.finish()
            }
        }
    }
}
