package com.tacmed.ai.di

import android.content.Context
import com.tacmed.ai.data.local.TacMedDatabase
import com.tacmed.ai.data.preferences.UserPreferencesRepository
import com.tacmed.ai.data.repository.TacMedRepository
import com.tacmed.ai.domain.ai.ClarificationEngine
import com.tacmed.ai.domain.ai.HybridTriageDispatcher
import com.tacmed.ai.domain.ai.RagKnowledgeLoader
import com.tacmed.ai.domain.ai.RagProtocolDocument
import com.tacmed.ai.domain.ai.Tier1ReflexMatcher
import com.tacmed.ai.domain.ai.Tier2VectorClassifier
import com.tacmed.ai.domain.ai.Tier3LocalLlmEngine
import com.tacmed.ai.domain.safety.MarchStateMachine
import com.tacmed.ai.domain.safety.MedicationSafetyGatekeeper
import com.tacmed.ai.notifications.ReminderScheduler

/**
 * Lightweight Manual Dependency Injection container initialized in [com.tacmed.ai.TacMedApplication].
 * Wires Phases 1–4 offline data, deterministic safety, neuro-symbolic AI, and local reminders.
 */
class AppContainer(context: Context) {

    private val appContext: Context = context.applicationContext

    // Phase 1: Persistence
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

    // Phase 2: Deterministic Clinical Safety Engine
    val marchStateMachine: MarchStateMachine by lazy {
        MarchStateMachine()
    }

    val medicationSafetyGatekeeper: MedicationSafetyGatekeeper by lazy {
        MedicationSafetyGatekeeper()
    }

    // Phase 3: Three-Tier Zero-Latency Dispatcher & Offline Ukrainian RAG
    val ragDocuments: List<RagProtocolDocument> by lazy {
        RagKnowledgeLoader.loadFromAssets(appContext)
    }

    val tier1ReflexMatcher: Tier1ReflexMatcher by lazy {
        Tier1ReflexMatcher()
    }

    val tier2VectorClassifier: Tier2VectorClassifier by lazy {
        Tier2VectorClassifier(documents = ragDocuments)
    }

    val tier3LocalLlmEngine: Tier3LocalLlmEngine by lazy {
        Tier3LocalLlmEngine(
            context = appContext,
            gatekeeper = medicationSafetyGatekeeper
        )
    }

    val clarificationEngine: ClarificationEngine by lazy {
        ClarificationEngine()
    }

    val hybridTriageDispatcher: HybridTriageDispatcher by lazy {
        HybridTriageDispatcher(
            tier1Matcher = tier1ReflexMatcher,
            tier2Classifier = tier2VectorClassifier,
            tier3LlmRuntime = tier3LocalLlmEngine,
            marchStateMachine = marchStateMachine,
            safetyGatekeeper = medicationSafetyGatekeeper,
            clarificationEngine = clarificationEngine
        )
    }

    // Phase 4: Local Routine Notification Scheduler
    val reminderScheduler: ReminderScheduler by lazy {
        ReminderScheduler(appContext)
    }
}
