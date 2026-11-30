package com.tacmed.ai.data.repository

import com.tacmed.ai.data.local.dao.CasualtyCardDao
import com.tacmed.ai.data.local.dao.MedicalProfileDao
import com.tacmed.ai.data.local.dao.ReminderCommandDao
import com.tacmed.ai.data.local.entity.CasualtyCardEntity
import com.tacmed.ai.data.local.entity.MedicalProfileEntity
import com.tacmed.ai.data.local.entity.ReminderCommandEntity
import kotlinx.coroutines.flow.Flow

/**
 * Unified offline data repository wrapping all Room DAOs.
 */
class TacMedRepository(
    private val medicalProfileDao: MedicalProfileDao,
    private val reminderCommandDao: ReminderCommandDao,
    private val casualtyCardDao: CasualtyCardDao
) {
    // region Medical Profile
    fun observeProfile(): Flow<MedicalProfileEntity?> = medicalProfileDao.observeProfile()

    suspend fun getProfileOrDefault(): MedicalProfileEntity {
        return medicalProfileDao.getProfile() ?: MedicalProfileEntity.defaultMockProfile().also {
            medicalProfileDao.upsertProfile(it)
        }
    }

    suspend fun saveProfile(profile: MedicalProfileEntity) {
        medicalProfileDao.upsertProfile(
            profile.copy(
                id = MedicalProfileEntity.SINGLETON_ID,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
    }
    // endregion

    // region Routine Reminders
    fun observeReminders(): Flow<List<ReminderCommandEntity>> = reminderCommandDao.observeAllReminders()

    suspend fun getEnabledReminders(): List<ReminderCommandEntity> =
        reminderCommandDao.getEnabledReminders()

    suspend fun getReminderById(id: Long): ReminderCommandEntity? =
        reminderCommandDao.getReminderById(id)

    suspend fun addReminder(reminder: ReminderCommandEntity): Long =
        reminderCommandDao.insertReminder(reminder)

    suspend fun updateReminder(reminder: ReminderCommandEntity) =
        reminderCommandDao.updateReminder(reminder)

    suspend fun setReminderEnabled(id: Long, enabled: Boolean) =
        reminderCommandDao.setEnabled(id, enabled)

    suspend fun deleteReminder(id: Long) =
        reminderCommandDao.deleteReminderById(id)
    // endregion

    // region TCCC Casualty Cards (DD Form 1380)
    fun observeCasualtyCards(): Flow<List<CasualtyCardEntity>> = casualtyCardDao.observeAllCards()

    suspend fun getCasualtyCardById(id: Long): CasualtyCardEntity? =
        casualtyCardDao.getCardById(id)

    suspend fun saveCasualtyCard(card: CasualtyCardEntity): Long =
        casualtyCardDao.insertCard(card)

    suspend fun updateCasualtyCard(card: CasualtyCardEntity) =
        casualtyCardDao.updateCard(card)

    suspend fun deleteCasualtyCard(id: Long) =
        casualtyCardDao.deleteCardById(id)
    // endregion
}
