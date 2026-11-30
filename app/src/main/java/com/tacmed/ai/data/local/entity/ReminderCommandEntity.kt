package com.tacmed.ai.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Local scheduled medication/routine reminder command persisted in Room
 * and executed offline via WorkManager/AlarmManager.
 */
@Entity(tableName = "reminder_commands")
data class ReminderCommandEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val title: String,
    val dosageNote: String,
    val hour: Int,
    val minute: Int,
    val repeatDaily: Boolean = true,
    val isEnabled: Boolean = true,
    val workRequestTag: String,
    val createdAtEpochMs: Long
) {
    /**
     * Formats reminder time in 24-hour HH:mm notation.
     */
    fun formattedTime(): String = "%02d:%02d".format(hour.coerceIn(0, 23), minute.coerceIn(0, 59))

    companion object {
        fun defaultSeedReminders(nowMs: Long = System.currentTimeMillis()): List<ReminderCommandEntity> =
            listOf(
                ReminderCommandEntity(
                    title = "Вколоти інсулін",
                    dosageNote = "Базальний інсулін 12 ОД підшкірно перед сніданком",
                    hour = 8,
                    minute = 0,
                    repeatDaily = true,
                    isEnabled = true,
                    workRequestTag = "tacmed_reminder_seed_insulin",
                    createdAtEpochMs = nowMs
                ),
                ReminderCommandEntity(
                    title = "Випити вітаміни",
                    dosageNote = "Комплекс вітаміну D3 + магній під час обіду",
                    hour = 13,
                    minute = 0,
                    repeatDaily = true,
                    isEnabled = true,
                    workRequestTag = "tacmed_reminder_seed_vitamins",
                    createdAtEpochMs = nowMs
                )
            )
    }
}
