package com.tacmed.ai.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.tacmed.ai.di.AppContainer
import com.tacmed.ai.ui.screens.assistant.AssistantViewModel
import com.tacmed.ai.ui.screens.profile.ProfileViewModel
import com.tacmed.ai.ui.screens.settings.SettingsViewModel

/**
 * Manual DI ViewModelProvider.Factory bridging [AppContainer] to Compose screens.
 */
class TacMedViewModelFactory(
    private val container: AppContainer
) : ViewModelProvider.Factory {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
        modelClass.isAssignableFrom(AssistantViewModel::class.java) -> AssistantViewModel(
            repository = container.repository,
            dispatcher = container.hybridTriageDispatcher,
            marchStateMachine = container.marchStateMachine,
            safetyGatekeeper = container.medicationSafetyGatekeeper,
            clarificationEngine = container.clarificationEngine
        ) as T

        modelClass.isAssignableFrom(ProfileViewModel::class.java) -> ProfileViewModel(
            repository = container.repository,
            userPreferencesRepository = container.userPreferencesRepository,
            reminderScheduler = container.reminderScheduler
        ) as T

        modelClass.isAssignableFrom(SettingsViewModel::class.java) -> SettingsViewModel(
            userPreferencesRepository = container.userPreferencesRepository,
            repository = container.repository,
            reminderScheduler = container.reminderScheduler,
            tier2Classifier = container.tier2VectorClassifier,
            tier3LlmEngine = container.tier3LocalLlmEngine
        ) as T

        else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
