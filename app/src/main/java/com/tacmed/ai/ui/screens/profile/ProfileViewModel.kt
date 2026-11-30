package com.tacmed.ai.ui.screens.profile

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tacmed.ai.data.local.entity.MedicalProfileEntity
import com.tacmed.ai.data.local.entity.ReminderCommandEntity
import com.tacmed.ai.data.preferences.UserPreferencesRepository
import com.tacmed.ai.data.repository.TacMedRepository
import com.tacmed.ai.notifications.NotificationHelper
import com.tacmed.ai.notifications.ReminderScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ProfileUiState(
    val profile: MedicalProfileEntity = MedicalProfileEntity.defaultMockProfile(),
    val reminders: List<ReminderCommandEntity> = emptyList(),
    val statusMessageUk: String? = null
)

class ProfileViewModel(
    private val repository: TacMedRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val reminderScheduler: ReminderScheduler
) : ViewModel() {

    private val _uiState = MutableStateFlow(ProfileUiState())
    val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.getProfileOrDefault()
        }
        viewModelScope.launch {
            repository.observeProfile().collect { profile ->
                if (profile != null) {
                    _uiState.update { it.copy(profile = profile) }
                }
            }
        }
        viewModelScope.launch {
            repository.observeReminders().collect { reminders ->
                _uiState.update { it.copy(reminders = reminders) }
                val prefs = userPreferencesRepository.preferencesFlow.first()
                reminderScheduler.syncReminders(reminders, prefs.notificationsEnabled)
            }
        }
    }

    fun saveProfile(
        fullName: String,
        age: Int,
        heightCm: Int,
        weightKg: Int,
        bloodType: String,
        allergies: String,
        specialDiagnoses: String,
        emergencyNotes: String
    ) {
        viewModelScope.launch {
            val updated = _uiState.value.profile.copy(
                fullName = fullName.trim().ifBlank { "Олександр Коваленко" },
                age = age.coerceIn(1, 120),
                heightCm = heightCm.coerceIn(50, 250),
                weightKg = weightKg.coerceIn(10, 300),
                bloodType = bloodType.trim().ifBlank { "Не вказано" },
                allergies = allergies.trim(),
                specialDiagnoses = specialDiagnoses.trim(),
                emergencyNotes = emergencyNotes.trim(),
                updatedAtEpochMs = System.currentTimeMillis()
            )
            repository.saveProfile(updated)
            _uiState.update {
                it.copy(statusMessageUk = "✅ Медичний профіль збережено офлайн та синхронізовано зі шлюзом безпеки.")
            }
        }
    }

    fun saveReminder(
        existingId: Long?,
        title: String,
        dosageNote: String,
        hour: Int,
        minute: Int,
        repeatDaily: Boolean
    ) {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return

        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val prefs = userPreferencesRepository.preferencesFlow.first()

            if (existingId != null && existingId > 0L) {
                val existing = repository.getReminderById(existingId)
                val updated = (existing ?: ReminderCommandEntity(
                    id = existingId,
                    title = cleanTitle,
                    dosageNote = dosageNote.trim(),
                    hour = hour.coerceIn(0, 23),
                    minute = minute.coerceIn(0, 59),
                    repeatDaily = repeatDaily,
                    isEnabled = true,
                    workRequestTag = "tacmed_reminder_$existingId",
                    createdAtEpochMs = now
                )).copy(
                    title = cleanTitle,
                    dosageNote = dosageNote.trim(),
                    hour = hour.coerceIn(0, 23),
                    minute = minute.coerceIn(0, 59),
                    repeatDaily = repeatDaily
                )
                repository.updateReminder(updated)
                if (prefs.notificationsEnabled && updated.isEnabled) {
                    reminderScheduler.scheduleReminder(updated)
                } else {
                    reminderScheduler.cancelReminder(updated)
                }
                _uiState.update {
                    it.copy(statusMessageUk = "✅ Нагадування «$cleanTitle» (${updated.formattedTime()}) оновлено.")
                }
            } else {
                val newEntity = ReminderCommandEntity(
                    title = cleanTitle,
                    dosageNote = dosageNote.trim(),
                    hour = hour.coerceIn(0, 23),
                    minute = minute.coerceIn(0, 59),
                    repeatDaily = repeatDaily,
                    isEnabled = true,
                    workRequestTag = "tacmed_reminder_$now",
                    createdAtEpochMs = now
                )
                val insertedId = repository.addReminder(newEntity)
                val persisted = newEntity.copy(id = insertedId, workRequestTag = "tacmed_reminder_$insertedId")
                repository.updateReminder(persisted)
                if (prefs.notificationsEnabled) {
                    reminderScheduler.scheduleReminder(persisted)
                }
                _uiState.update {
                    it.copy(statusMessageUk = "✅ Нагадування «$cleanTitle» на ${persisted.formattedTime()} заплановано офлайн.")
                }
            }
        }
    }

    fun toggleReminder(reminder: ReminderCommandEntity, enabled: Boolean) {
        viewModelScope.launch {
            repository.setReminderEnabled(reminder.id, enabled)
            val prefs = userPreferencesRepository.preferencesFlow.first()
            val updated = reminder.copy(isEnabled = enabled)
            if (enabled && prefs.notificationsEnabled) {
                reminderScheduler.scheduleReminder(updated)
            } else {
                reminderScheduler.cancelReminder(updated)
            }
        }
    }

    fun deleteReminder(reminder: ReminderCommandEntity) {
        viewModelScope.launch {
            reminderScheduler.cancelReminder(reminder)
            repository.deleteReminder(reminder.id)
            _uiState.update {
                it.copy(statusMessageUk = "🗑️ Нагадування «${reminder.title}» видалено.")
            }
        }
    }

    fun triggerTestNotification(context: Context, reminder: ReminderCommandEntity) {
        val sent = NotificationHelper.showReminderNotification(
            context = context,
            reminderId = reminder.id,
            titleUk = reminder.title,
            dosageNoteUk = reminder.dosageNote,
            formattedTime = reminder.formattedTime()
        )
        _uiState.update {
            it.copy(
                statusMessageUk = if (sent) {
                    "🔔 Тестове локальне сповіщення «${reminder.title}» надіслано."
                } else {
                    "⚠️ Немає дозволу на сповіщення. Надайте дозвіл у вкладці «Налаштування»."
                }
            )
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessageUk = null) }
    }
}
