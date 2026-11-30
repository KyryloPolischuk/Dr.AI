package com.tacmed.ai.ui.screens.settings

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tacmed.ai.data.preferences.AppThemeMode
import com.tacmed.ai.data.preferences.UserPreferences
import com.tacmed.ai.data.preferences.UserPreferencesRepository
import com.tacmed.ai.data.repository.TacMedRepository
import com.tacmed.ai.domain.ai.LocalLlmStatus
import com.tacmed.ai.domain.ai.Tier2VectorClassifier
import com.tacmed.ai.domain.ai.Tier3LocalLlmEngine
import com.tacmed.ai.notifications.ReminderScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class SettingsUiState(
    val preferences: UserPreferences = UserPreferences(),
    val llmStatus: LocalLlmStatus,
    val indexedProtocolCount: Int,
    val isImportingModel: Boolean = false,
    val statusBannerUk: String? = null
)

class SettingsViewModel(
    private val userPreferencesRepository: UserPreferencesRepository,
    private val repository: TacMedRepository,
    private val reminderScheduler: ReminderScheduler,
    private val tier2Classifier: Tier2VectorClassifier,
    private val tier3LlmEngine: Tier3LocalLlmEngine
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        SettingsUiState(
            llmStatus = tier3LlmEngine.resolveAndInspectModel(null),
            indexedProtocolCount = tier2Classifier.indexedProtocolCount()
        )
    )
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            userPreferencesRepository.preferencesFlow.collect { prefs ->
                val modelStatus = tier3LlmEngine.resolveAndInspectModel(prefs.customLlmModelPath)
                _uiState.update {
                    it.copy(
                        preferences = prefs,
                        llmStatus = modelStatus
                    )
                }
            }
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch {
            userPreferencesRepository.setThemeMode(mode)
        }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setNotificationsEnabled(enabled)
            val reminders = repository.getEnabledReminders()
            reminderScheduler.syncReminders(reminders, enabled)
            _uiState.update {
                it.copy(
                    statusBannerUk = if (enabled) {
                        "🔔 Локальні нагадування увімкнено та переплановано."
                    } else {
                        "🔕 Локальні нагадування вимкнено."
                    }
                )
            }
        }
    }

    /**
     * Imports a local MediaPipe GenAI weight file (.task / .bin / .litertlm) via Android SAF
     * completely offline into app-private storage.
     */
    fun importModelFromUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isImportingModel = true,
                    statusBannerUk = "Копіювання локальної моделі в захищене сховище..."
                )
            }

            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val fileName = resolveDisplayName(context, uri) ?: "local_llm_model.task"
                    val modelsDir = File(context.filesDir, Tier3LocalLlmEngine.MODELS_DIR_NAME).apply {
                        mkdirs()
                    }
                    // Keep storage clean by removing older imported weight files
                    modelsDir.listFiles()?.forEach { it.delete() }
                    val destFile = File(modelsDir, fileName)
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        destFile.outputStream().use { output ->
                            input.copyTo(output, bufferSize = 64 * 1024)
                        }
                    } ?: error("Не вдалося відкрити вибраний файл моделі")
                    destFile.absolutePath
                }
            }

            result.fold(
                onSuccess = { copiedPath ->
                    userPreferencesRepository.setCustomLlmModelPath(copiedPath)
                    val refreshed = tier3LlmEngine.resolveAndInspectModel(copiedPath)
                    _uiState.update {
                        it.copy(
                            isImportingModel = false,
                            llmStatus = refreshed,
                            statusBannerUk = "✅ Локальну модель успішно імпортовано офлайн: ${refreshed.activeModelName ?: copiedPath}"
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isImportingModel = false,
                            statusBannerUk = "⚠️ Помилка імпорту моделі: ${error.localizedMessage ?: "невідома помилка"}"
                        )
                    }
                }
            )
        }
    }

    fun clearImportedModel(context: Context) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                tier3LlmEngine.releaseModel()
                File(context.filesDir, Tier3LocalLlmEngine.MODELS_DIR_NAME)
                    .listFiles()
                    ?.forEach { it.delete() }
            }
            userPreferencesRepository.setCustomLlmModelPath(null)
            val refreshed = tier3LlmEngine.resolveAndInspectModel(null)
            _uiState.update {
                it.copy(
                    llmStatus = refreshed,
                    statusBannerUk = "Локальну модель видалено — активовано офлайн RAG-синтез."
                )
            }
        }
    }

    fun clearStatusBanner() {
        _uiState.update { it.copy(statusBannerUk = null) }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? {
        return context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (nameIdx >= 0 && cursor.moveToFirst()) cursor.getString(nameIdx) else null
        }
    }
}
