package com.tacmed.ai.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.tacmed.ai.data.local.entity.ReminderCommandEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ReminderCommandDao {
    @Query("SELECT * FROM reminder_commands ORDER BY hour ASC, minute ASC, id ASC")
    fun observeAllReminders(): Flow<List<ReminderCommandEntity>>

    @Query("SELECT * FROM reminder_commands WHERE isEnabled = 1 ORDER BY hour ASC, minute ASC")
    suspend fun getEnabledReminders(): List<ReminderCommandEntity>

    @Query("SELECT * FROM reminder_commands WHERE id = :id LIMIT 1")
    suspend fun getReminderById(id: Long): ReminderCommandEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReminder(reminder: ReminderCommandEntity): Long

    @Update
    suspend fun updateReminder(reminder: ReminderCommandEntity)

    @Query("UPDATE reminder_commands SET isEnabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("DELETE FROM reminder_commands WHERE id = :id")
    suspend fun deleteReminderById(id: Long)
}
