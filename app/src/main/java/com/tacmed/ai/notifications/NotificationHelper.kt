package com.tacmed.ai.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.tacmed.ai.MainActivity
import com.tacmed.ai.R

/**
 * Manages 100% offline local notification channels, runtime permission checks,
 * and Ukrainian medical reminder notification rendering.
 */
object NotificationHelper {

    const val CHANNEL_ID_REMINDERS = "tacmed_routine_reminders"
    private const val CHANNEL_NAME_UK = "Медичні нагадування"
    private const val CHANNEL_DESC_UK = "Локальні офлайн-нагадування про прийом ліків, інсуліну та вітамінів"

    fun ensureChannelCreated(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID_REMINDERS,
            CHANNEL_NAME_UK,
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = CHANNEL_DESC_UK
            enableVibration(true)
        }
        manager.createNotificationChannel(channel)
    }

    /**
     * Checks both Android 13+ POST_NOTIFICATIONS runtime permission and system-level app notification state.
     */
    fun hasNotificationPermission(context: Context): Boolean {
        val runtimeGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return runtimeGranted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /**
     * Displays a local Ukrainian routine reminder notification if permission is granted.
     */
    fun showReminderNotification(
        context: Context,
        reminderId: Long,
        titleUk: String,
        dosageNoteUk: String,
        formattedTime: String
    ): Boolean {
        if (!hasNotificationPermission(context)) return false
        ensureChannelCreated(context)

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            reminderId.toInt(),
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val bodyUk = if (dosageNoteUk.isNotBlank()) {
            "$dosageNoteUk • $formattedTime"
        } else {
            "Запланований час прийому: $formattedTime"
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID_REMINDERS)
            .setSmallIcon(R.drawable.ic_notification_med)
            .setContentTitle("ТакМед ШІ • $titleUk")
            .setContentText(bodyUk)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyUk))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .build()

        return try {
            NotificationManagerCompat.from(context).notify(notificationIdFor(reminderId), notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    /**
     * Opens system Android App Notification Settings so the user can grant or revoke permissions.
     */
    fun openAppNotificationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun notificationIdFor(reminderId: Long): Int =
        (10_000 + (reminderId % 50_000)).toInt()
}
