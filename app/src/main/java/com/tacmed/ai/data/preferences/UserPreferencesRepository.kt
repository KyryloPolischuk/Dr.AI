package com.tacmed.ai.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.tacMedPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "tacmed_user_preferences"
)

enum class AppThemeMode {
    LIGHT,
    DARK,
    SYSTEM
}

data class UserPreferences(
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val notificationsEnabled: Boolean = true,
    val customLlmModelPath: String? = null,
    val hasCompletedOnboarding: Boolean = false
)

/**
 * Local DataStore Preferences repository managing UI theme mode,
 * routine notification preference, and optional sideloaded MediaPipe LLM path.
 */
class UserPreferencesRepository(
    private val dataStore: DataStore<Preferences>
) {
    constructor(context: Context) : this(context.applicationContext.tacMedPreferencesDataStore)

    val preferencesFlow: Flow<UserPreferences> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            val themeName = prefs[KEY_THEME_MODE] ?: AppThemeMode.DARK.name
            val themeMode = runCatching { AppThemeMode.valueOf(themeName) }
                .getOrDefault(AppThemeMode.DARK)
            UserPreferences(
                themeMode = themeMode,
                notificationsEnabled = prefs[KEY_NOTIFICATIONS_ENABLED] ?: true,
                customLlmModelPath = prefs[KEY_CUSTOM_LLM_MODEL_PATH]?.takeIf { it.isNotBlank() },
                hasCompletedOnboarding = prefs[KEY_HAS_COMPLETED_ONBOARDING] ?: false
            )
        }

    suspend fun setThemeMode(mode: AppThemeMode) {
        dataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = mode.name
        }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_NOTIFICATIONS_ENABLED] = enabled
        }
    }

    suspend fun setCustomLlmModelPath(path: String?) {
        dataStore.edit { prefs ->
            if (path.isNullOrBlank()) {
                prefs.remove(KEY_CUSTOM_LLM_MODEL_PATH)
            } else {
                prefs[KEY_CUSTOM_LLM_MODEL_PATH] = path
            }
        }
    }

    suspend fun setHasCompletedOnboarding(completed: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_HAS_COMPLETED_ONBOARDING] = completed
        }
    }

    companion object {
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        private val KEY_CUSTOM_LLM_MODEL_PATH = stringPreferencesKey("custom_llm_model_path")
        private val KEY_HAS_COMPLETED_ONBOARDING = booleanPreferencesKey("has_completed_onboarding")
    }
}
