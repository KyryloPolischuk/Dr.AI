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
 * Every text emission has already passed through [MedicationSafetyGatekeeper] and
 * [LlmWidgetTagParser] (stripping raw `[WIDGET_*]` directives cleanly).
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
 * Neuro-Symbolic Three-Tier Zero-Latency Dispatcher (100% Offline, Zero Hardcoded Symptom Branches).
 *
 * Cascade:
 * 1. Tier 1 ([Tier1ReflexMatcher]): Sub-20ms deterministic reflex for critical life-threatening markers.
 * 2. Tier 2 ([Tier2VectorClassifier]): Local Ukrainian vector similarity search (direct return for
 *    first-turn trauma/offline lookups; top-2 RAG retrieval for LLM context).
 * 3. Tier 3 ([LocalLlmRuntime]): On-device MediaPipe GenAI quantized LLM receiving full recent
 *    conversation history (last 4–6 turns), patient context, and top-2 RAG chunks, parsed generically
 *    by [LlmWidgetTagParser] for dynamic clarifying widgets.
 *
 * Safety Invariant:
 * Every Tier 1, Tier 2, and Tier 3 output is unconditionally vetted by [MedicationSafetyGatekeeper].
 */
class HybridTriageDispatcher(
    private val tier1Matcher: Tier1ReflexMatcher,
    private val tier2Classifier: Tier2VectorClassifier,
    private val tier3LlmRuntime: LocalLlmRuntime,
    private val marchStateMachine: MarchStateMachine,
    private val safetyGatekeeper: MedicationSafetyGatekeeper
) {

    fun dispatch(
        queryUk: String,
        currentClinicalState: CasualtyClinicalState,
        medicalProfile: MedicalProfileEntity?,
        conversationHistory: List<ConversationTurn> = emptyList(),
        forceLlmContextFollowUp: Boolean = false
    ): Flow<TriageDispatchUpdate> = flow {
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

        // Combine recent user utterances for contextual RAG retrieval during multi-turn conversations
        val ragQuery = buildRagRetrievalQuery(queryUk, conversationHistory)
        val tier2Result = tier2Classifier.classify(ragQuery, topK = 2)
        val bestMatch = tier2Result.bestMatch
        val backendMode = tier3LlmRuntime.currentBackendMode()
        val isMultiTurn = forceLlmContextFollowUp || conversationHistory.isNotEmpty()

        // === TIER 2: Direct Vector Protocol Return (First-turn trauma or offline-no-LLM fallback) ===
        // When a real MediaPipe LLM is active, general non-trauma queries and all multi-turn follow-ups
        // flow to Tier 3 so the LLM can reason contextually and emit universal [WIDGET_*] directives.
        val shouldServeDirectlyFromTier2 = !isMultiTurn &&
            tier2Result.isConfidentMatch &&
            bestMatch != null &&
            (bestMatch.document.isTraumaProtocol() || backendMode == InferenceBackendMode.GROUNDED_LOCAL_RAG_FALLBACK)

        if (shouldServeDirectlyFromTier2) {
            val doc = bestMatch.document
            val isTrauma = doc.isTraumaProtocol()
            val rawProtocolUk = buildString {
                append(doc.formatUkrainianProtocol())
                if (medicalProfile != null && (medicalProfile.allergies.isNotBlank() || medicalProfile.specialDiagnoses.isNotBlank())) {
                    val notes = buildList {
                        if (medicalProfile.allergies.isNotBlank()) add("алергії: ${medicalProfile.allergies}")
                        if (medicalProfile.specialDiagnoses.isNotBlank()) add("діагнози: ${medicalProfile.specialDiagnoses}")
                    }
                    append("\n\nВрахуйте дані вашого профілю (${notes.joinToString("; ")}).")
                }
            }
            val sanitized = safetyGatekeeper.enforceSafetyOnResponse(rawProtocolUk, syncedState)
            val finalState = recordBlockedAuditIfNeeded(syncedState, sanitized.detectedUnsafeTerms)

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
                    clarifyingWidget = null
                )
            )
            return@flow
        }

        // === TIER 3: Universal On-Device MediaPipe LLM (with RAG + Conversation History + Generic Widget Parser) ===
        val startNs = System.nanoTime()
        val ragContext = tier2Result.topCandidates
            .filter { it.similarityScore >= 0.14 }
            .map { it.document }
        val inferredTrauma = ragContext.firstOrNull()?.isTraumaProtocol() == true &&
            (tier2Result.bestMatch?.similarityScore ?: 0.0) >= 0.28

        val rawAccumulator = StringBuilder()
        var lastSanitized = safetyGatekeeper.enforceSafetyOnResponse("", syncedState)

        tier3LlmRuntime.streamResponse(
            queryUk = queryUk,
            ragContext = ragContext,
            profile = medicalProfile,
            clinicalState = syncedState,
            conversationHistory = conversationHistory.takeLast(6)
        ).collect { token ->
            rawAccumulator.append(token)
            val displayChunk = LlmWidgetTagParser.stripForStreaming(rawAccumulator.toString())
            lastSanitized = safetyGatekeeper.enforceSafetyOnResponse(displayChunk, syncedState)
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
                    recommendedWidget = RecommendedWidget.NONE,
                    clarifyingWidget = null
                )
            )
        }

        val finalElapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
        val parsedOutput = LlmWidgetTagParser.parse(
            rawText = rawAccumulator.toString(),
            widgetContextId = "llm_${System.nanoTime()}"
        )
        val finalSanitized = safetyGatekeeper.enforceSafetyOnResponse(parsedOutput.cleanTextUk, syncedState)
        val finalState = recordBlockedAuditIfNeeded(syncedState, finalSanitized.detectedUnsafeTerms)

        emit(
            TriageDispatchUpdate(
                tier = DispatchTier.TIER_3_LLM,
                backendMode = backendMode,
                latencyMs = finalElapsedMs,
                matchedProtocolId = ragContext.firstOrNull()?.id,
                matchedProtocolTitleUk = ragContext.firstOrNull()?.titleUk,
                isTraumaContext = inferredTrauma,
                safeTextUk = finalSanitized.safeTextUk.ifBlank {
                    "Опишіть симптоми трохи детальніше, щоб я міг надати точний план дій."
                },
                isStreamingComplete = true,
                wasSafetyOverridden = finalSanitized.wasOverridden,
                safetyOverrideBannerUk = finalSanitized.overrideBannerUk,
                detectedUnsafeTerms = finalSanitized.detectedUnsafeTerms,
                updatedClinicalState = finalState,
                recommendedWidget = RecommendedWidget.NONE,
                clarifyingWidget = parsedOutput.widget
            )
        )
    }

    private fun buildRagRetrievalQuery(
        currentQueryUk: String,
        history: List<ConversationTurn>
    ): String {
        if (history.isEmpty()) return currentQueryUk
        val recentUserTurns = history
            .filter { it.isUser }
            .takeLast(2)
            .map { it.textUk }
        return (recentUserTurns + currentQueryUk).joinToString(" ")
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
