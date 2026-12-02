package com.tacmed.ai.domain.ai

import com.tacmed.ai.data.local.entity.MedicalProfileEntity
import com.tacmed.ai.domain.safety.CasualtyClinicalState
import com.tacmed.ai.domain.safety.ClinicalTrigger
import com.tacmed.ai.domain.safety.MarchEvent
import com.tacmed.ai.domain.safety.MarchStateMachine
import com.tacmed.ai.domain.safety.MedicationSafetyGatekeeper
import com.tacmed.ai.domain.safety.RecommendedWidget
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Identifies which tier of the Three-Tier Zero-Latency Dispatcher handled the user query.
 */
enum class DispatchTier(val labelUk: String) {
    TIER_1_REFLEX("Рівень 1 • Рефлекс"),
    TIER_2_VECTOR("Рівень 2 • Векторний RAG"),
    TIER_3_LLM("Рівень 3 • Локальний ШІ")
}

/**
 * Reactive emission from [HybridTriageDispatcher] streamed directly to the Assistant UI.
 * Every text emission has already passed through [MedicationSafetyGatekeeper].
 */
data class TriageDispatchUpdate(
    val tier: DispatchTier,
    val backendMode: InferenceBackendMode? = null,
    val latencyMs: Double,
    val confidenceScore: Double? = null,
    val matchedProtocolId: String? = null,
    val matchedProtocolTitleUk: String? = null,
    val isTraumaContext: Boolean = false,
    val safeTextUk: String,
    val isStreamingComplete: Boolean,
    val wasSafetyOverridden: Boolean,
    val safetyOverrideBannerUk: String? = null,
    val detectedUnsafeTerms: List<String> = emptyList(),
    val triggeredClinicalEvent: ClinicalTrigger? = null,
    val updatedClinicalState: CasualtyClinicalState,
    val recommendedWidget: RecommendedWidget = RecommendedWidget.NONE,
    val clarifyingWidget: ClarifyingWidgetSpec? = null
)

/**
 * Neuro-Symbolic Three-Tier Zero-Latency Dispatcher.
 *
 * Dispatch cascade:
 * 1. Tier 1 ([Tier1ReflexMatcher]): Sub-20ms deterministic Ukrainian Regex/Keyword match for critical emergencies.
 * 2. Tier 2 ([Tier2VectorClassifier]): Local TF-IDF + char n-gram cosine similarity over Ukrainian medical protocols.
 * 3. Tier 3 ([LocalLlmRuntime]): On-device MediaPipe GenAI quantized LLM (or Offline Grounded RAG Streamer fallback)
 *    with token streaming.
 *
 * Safety Invariant:
 * Every Tier 1, Tier 2, and Tier 3 output (including every streamed LLM chunk) is unconditionally vetted
 * and overridden if unsafe by [MedicationSafetyGatekeeper].
 */
class HybridTriageDispatcher(
    private val tier1Matcher: Tier1ReflexMatcher,
    private val tier2Classifier: Tier2VectorClassifier,
    private val tier3LlmRuntime: LocalLlmRuntime,
    private val marchStateMachine: MarchStateMachine,
    private val safetyGatekeeper: MedicationSafetyGatekeeper,
    private val clarificationEngine: ClarificationEngine = ClarificationEngine()
) {

    fun dispatch(
        queryUk: String,
        currentClinicalState: CasualtyClinicalState,
        medicalProfile: MedicalProfileEntity?
    ): Flow<TriageDispatchUpdate> = flow {
        // Strictly respect PatientContextMode: when medicalProfile == null ("Інша особа"), clear personal allergies/diagnoses
        val syncedState = marchStateMachine.reduce(
            currentClinicalState,
            MarchEvent.SyncPatientProfile(
                allergies = medicalProfile?.allergyList().orEmpty(),
                diagnoses = medicalProfile?.diagnosisList().orEmpty()
            )
        )

        // === TIER 1: Zero-Latency Reflex Matcher (<20 ms) ===
        val tier1Hit = tier1Matcher.match(queryUk)
        if (tier1Hit != null) {
            val nextState = marchStateMachine.reduce(
                syncedState,
                MarchEvent.ApplyExternalTrigger(tier1Hit.clinicalTrigger)
            )
            val sanitized = safetyGatekeeper.enforceSafetyOnResponse(tier1Hit.directiveUk, nextState)
            val finalState = recordBlockedAuditIfNeeded(nextState, sanitized.detectedUnsafeTerms)

            emit(
                TriageDispatchUpdate(
                    tier = DispatchTier.TIER_1_REFLEX,
                    latencyMs = tier1Hit.latencyMs,
                    matchedProtocolId = tier1Hit.ruleId,
                    matchedProtocolTitleUk = tier1Hit.titleUk,
                    isTraumaContext = true,
                    safeTextUk = sanitized.safeTextUk,
                    isStreamingComplete = true,
                    wasSafetyOverridden = sanitized.wasOverridden,
                    safetyOverrideBannerUk = sanitized.overrideBannerUk,
                    detectedUnsafeTerms = sanitized.detectedUnsafeTerms,
                    triggeredClinicalEvent = tier1Hit.clinicalTrigger,
                    updatedClinicalState = finalState,
                    recommendedWidget = tier1Hit.recommendedWidget
                )
            )
            return@flow
        }

        // === TIER 2: Local Vector Similarity Protocol Classifier ===
        val tier2Result = tier2Classifier.classify(queryUk, topK = 2)
        val bestMatch = tier2Result.bestMatch
        if (tier2Result.isConfidentMatch && bestMatch != null) {
            val doc = bestMatch.document
            val isTrauma = doc.isTraumaProtocol()
            val rawProtocolUk = buildString {
                append(doc.formatUkrainianProtocol())
                val relevantProfileNote = buildContextualProfileNote(doc.id, queryUk, medicalProfile)
                if (relevantProfileNote != null) {
                    append("\n\n").append(relevantProfileNote)
                }
            }
            val sanitized = safetyGatekeeper.enforceSafetyOnResponse(rawProtocolUk, syncedState)
            val finalState = recordBlockedAuditIfNeeded(syncedState, sanitized.detectedUnsafeTerms)
            val clarifyingWidget = clarificationEngine.suggestWidgetForProtocol(doc.id, queryUk)

            emit(
                TriageDispatchUpdate(
                    tier = DispatchTier.TIER_2_VECTOR,
                    latencyMs = tier2Result.latencyMs,
                    confidenceScore = bestMatch.similarityScore,
                    matchedProtocolId = doc.id,
                    matchedProtocolTitleUk = doc.titleUk,
                    isTraumaContext = isTrauma,
                    safeTextUk = sanitized.safeTextUk,
                    isStreamingComplete = true,
                    wasSafetyOverridden = sanitized.wasOverridden,
                    safetyOverrideBannerUk = sanitized.overrideBannerUk,
                    detectedUnsafeTerms = sanitized.detectedUnsafeTerms,
                    updatedClinicalState = finalState,
                    recommendedWidget = doc.resolvedWidget(),
                    clarifyingWidget = clarifyingWidget
                )
            )
            return@flow
        }

        // === TIER 3: On-Device MediaPipe LLM / Offline Grounded RAG Streaming ===
        val startNs = System.nanoTime()
        val ragContext = tier2Result.topCandidates
            .filter { it.similarityScore >= 0.14 }
            .map { it.document }
        val backendMode = tier3LlmRuntime.currentBackendMode()
        val inferredTrauma = ragContext.firstOrNull()?.isTraumaProtocol() == true
        val fallbackWidget = if (!inferredTrauma) {
            ragContext.firstOrNull()?.let { clarificationEngine.suggestWidgetForProtocol(it.id, queryUk) }
                ?: clarificationEngine.suggestFallbackWidget()
        } else {
            null
        }

        val rawAccumulator = StringBuilder()
        var lastSanitized = safetyGatekeeper.enforceSafetyOnResponse("", syncedState)

        tier3LlmRuntime.streamResponse(
            queryUk = queryUk,
            ragContext = ragContext,
            profile = medicalProfile,
            clinicalState = syncedState
        ).collect { token ->
            rawAccumulator.append(token)
            lastSanitized = safetyGatekeeper.enforceSafetyOnResponse(rawAccumulator.toString(), syncedState)
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
            emit(
                TriageDispatchUpdate(
                    tier = DispatchTier.TIER_3_LLM,
                    backendMode = backendMode,
                    latencyMs = elapsedMs,
                    matchedProtocolId = ragContext.firstOrNull()?.id,
                    matchedProtocolTitleUk = ragContext.firstOrNull()?.titleUk,
                    isTraumaContext = inferredTrauma,
                    safeTextUk = lastSanitized.safeTextUk,
                    isStreamingComplete = false,
                    wasSafetyOverridden = lastSanitized.wasOverridden,
                    safetyOverrideBannerUk = lastSanitized.overrideBannerUk,
                    detectedUnsafeTerms = lastSanitized.detectedUnsafeTerms,
                    updatedClinicalState = syncedState,
                    recommendedWidget = RecommendedWidget.NONE
                )
            )
        }

        val finalElapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
        val finalState = recordBlockedAuditIfNeeded(syncedState, lastSanitized.detectedUnsafeTerms)
        emit(
            TriageDispatchUpdate(
                tier = DispatchTier.TIER_3_LLM,
                backendMode = backendMode,
                latencyMs = finalElapsedMs,
                matchedProtocolId = ragContext.firstOrNull()?.id,
                matchedProtocolTitleUk = ragContext.firstOrNull()?.titleUk,
                isTraumaContext = inferredTrauma,
                safeTextUk = lastSanitized.safeTextUk.ifBlank {
                    "Опишіть симптоми трохи детальніше або оберіть варіант нижче."
                },
                isStreamingComplete = true,
                wasSafetyOverridden = lastSanitized.wasOverridden,
                safetyOverrideBannerUk = lastSanitized.overrideBannerUk,
                detectedUnsafeTerms = lastSanitized.detectedUnsafeTerms,
                updatedClinicalState = finalState,
                recommendedWidget = RecommendedWidget.NONE,
                clarifyingWidget = fallbackWidget
            )
        )
    }

    private fun buildContextualProfileNote(
        protocolId: String,
        queryUk: String,
        profile: MedicalProfileEntity?
    ): String? {
        if (profile == null) return null
        val notes = mutableListOf<String>()

        val diabetesRelevant = protocolId in setOf(
            "emergency_diabetic_hypoglycemia",
            "urgent_vomiting_nausea_poisoning",
            "urgent_high_fever",
            "urgent_fainting_syncope"
        )
        if (diabetesRelevant && profile.specialDiagnoses.contains("діабет", ignoreCase = true)) {
            notes += "Урахування вашого профілю (${profile.specialDiagnoses}): контролюйте рівень глюкози крові частіше."
        }

        val allergyRelevant = protocolId in setOf(
            "tccc_cwmp_analgesia",
            "urgent_allergic_reaction_anaphylaxis",
            "urgent_high_fever",
            "urgent_headache_migraine"
        ) || queryUk.contains("лік", ignoreCase = true) || queryUk.contains("таблет", ignoreCase = true)
        if (allergyRelevant && profile.allergies.isNotBlank()) {
            notes += "Алергії у вашому профілі: ${profile.allergies} — перевіряйте склад будь-яких ліків."
        }

        return notes.takeIf { it.isNotEmpty() }?.joinToString(" ")
    }

    private fun recordBlockedAuditIfNeeded(
        state: CasualtyClinicalState,
        detectedUnsafeTerms: List<String>
    ): CasualtyClinicalState {
        if (detectedUnsafeTerms.isEmpty()) return state
        val auditEntry = "Заблоковано Gatekeeper: ${detectedUnsafeTerms.joinToString(", ")}"
        return if (state.blockedMedicationsLog.contains(auditEntry)) {
            state
        } else {
            state.copy(blockedMedicationsLog = state.blockedMedicationsLog + auditEntry)
        }
    }
}
