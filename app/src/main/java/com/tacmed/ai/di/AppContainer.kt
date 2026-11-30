package com.tacmed.ai.di

import android.content.Context
import com.tacmed.ai.data.local.TacMedDatabase
import com.tacmed.ai.data.preferences.UserPreferencesRepository
import com.tacmed.ai.data.repository.TacMedRepository
import com.tacmed.ai.domain.safety.MarchStateMachine
import com.tacmed.ai.domain.safety.MedicationSafetyGatekeeper

/**
 * Lightweight Manual Dependency Injection container initialized in [com.tacmed.ai.TacMedApplication].
 * Keeps the neuro-symbolic architecture transparent, fast to build, and straightforward to test.
 */
class AppContainer(context: Context) {

    private val appContext: Context = context.applicationContext

    val database: TacMedDatabase by lazy {
        TacMedDatabase.create(appContext)
    }

    val repository: TacMedRepository by lazy {
        TacMedRepository(
            medicalProfileDao = database.medicalProfileDao(),
            reminderCommandDao = database.reminderCommandDao(),
            casualtyCardDao = database.casualtyCardDao()
        )
    }

    val userPreferencesRepository: UserPreferencesRepository by lazy {
        UserPreferencesRepository(appContext)
    }

    val marchStateMachine: MarchStateMachine by lazy {
        MarchStateMachine()
    }

    val medicationSafetyGatekeeper: MedicationSafetyGatekeeper by lazy {
        MedicationSafetyGatekeeper()
    }
}
