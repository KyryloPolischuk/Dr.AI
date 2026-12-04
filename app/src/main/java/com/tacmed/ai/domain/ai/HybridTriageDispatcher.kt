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
 * Identifies which tier of the Hybrid Dispatcher handled the user query.
 */
enum class DispatchTier(val labelUk: String) {
    TIER_1_REFLEX("Рівень 1 • Рефлекс"),
    TIER_2_VECTOR("Рівень 2 • Векторний RAG"),
    TIER_3_SEMANTIC("Рівень 3 • Нейронний пошук"),
    OUT_OF_DOMAIN("Поза медичною темою")
}

/**
 * Close alternative protocol candidate offered for quick in-card switching on ambiguous queries.
 */
data class ProtocolAlternativeOption(
    val protocolId: String,
    val titleUk: String,
    val score: Float
)

/**
 * Reactive emission from [HybridTriageDispatcher] delivered to the Assistant UI.
 * Every medical text emission has unconditionally passed through [MedicationSafetyGatekeeper].
 */
data class TriageDispatchUpdate(
    val tier: DispatchTier,
    val backendMode: InferenceBackendMode? = null,
    val latencyMs: Double,
    val confidenceScore: Double? = null,
    val matchedProtocolId: String? = null,
    val matchedProtocolTitleUk: String? = null,
    val isTraumaContext: Boolean = false,
    val isOutOfDomain: Boolean = false,
    val safeTextUk: String,
    val isStreamingComplete: Boolean,
    val wasSafetyOverridden: Boolean,
    val safetyOverrideBannerUk: String? = null,
    val detectedUnsafeTerms: List<String> = emptyList(),
    val triggeredClinicalEvent: ClinicalTrigger? = null,
    val updatedClinicalState: CasualtyClinicalState,
    val recommendedWidget: RecommendedWidget = RecommendedWidget.NONE,
    val clarifyingWidget: ClarifyingWidgetSpec? = null,
    val alternativeProtocols: List<ProtocolAlternativeOption> = emptyList()
)

/**
 * Neuro-Symbolic Hybrid Triage Dispatcher (100% Offline, Fast ONNX Semantic Search + OOD Filter).
 *
 * Cascade:
 * 1. Active protocol interactive branch routing (when user answers a clarifying CHOICE or SLIDER widget).
 * 2. Tier 1 ([Tier1ReflexMatcher]): Sub-20ms deterministic reflex for critical life-threatening markers.
 * 3. Tier 3 Semantic Neural Engine ([SemanticSearchRuntime] via `multilingual-e5-small` ONNX):
 *    strictly evaluates Out-of-Domain rejection (`bestMedicalScore < 0.78f` or
 *    `bestNonMedicalAnchorScore >= bestMedicalScore - 0.015f`) BEFORE returning any medical advice,
 *    and attaches up to 3 close alternative candidates (`score >= 0.78f` within `0.06f` of top match).
 * 4. Tier 2 ([Tier2VectorClassifier]): Graceful TF-IDF fallback when `.onnx` weights are not
 *    installed on the device yet (with non-medical rejection below threshold).
 *
 * Safety Invariant:
 * Every Tier 1, Tier 2, and Tier 3 medical output is unconditionally vetted by [MedicationSafetyGatekeeper].
 */
class HybridTriageDispatcher(
    private val tier1Matcher: Tier1ReflexMatcher,
    private val tier2Classifier: Tier2VectorClassifier,
    private val semanticRuntime: SemanticSearchRuntime,
    private val documents: List<RagProtocolDocument>,
    private val marchStateMachine: MarchStateMachine,
    private val safetyGatekeeper: MedicationSafetyGatekeeper
) {
    private val documentsById: Map<String, RagProtocolDocument> =
        documents.associateBy { it.id }

    @Volatile
    private var activeProtocolId: String? = null

    fun resetActiveProtocol() {
        activeProtocolId = null
    }

    internal fun activeProtocolId(): String? = activeProtocolId

    fun dispatch(
        queryUk: String,
        currentClinicalState: CasualtyClinicalState,
        medicalProfile: MedicalProfileEntity?,
        conversationHistory: List<ConversationTurn> = emptyList(),
        forceLlmContextFollowUp: Boolean = false
    ): Flow<TriageDispatchUpdate> = flow {
        val startNs = System.nanoTime()
        val syncedState = marchStateMachine.reduce(
            currentClinicalState,
            MarchEvent.SyncPatientProfile(
                allergies = medicalProfile?.allergyList().orEmpty(),
                diagnoses = medicalProfile?.diagnosisList().orEmpty()
            )
        )

        val currentActiveDoc = activeProtocolId?.let { documentsById[it] }

        // === 1. ACTIVE PROTOCOL CLARIFICATION BRANCHING ===
        if (currentActiveDoc?.clarificationFlow != null) {
            val matchedBranch = currentActiveDoc.clarificationFlow.matchBranch(queryUk)
            if (matchedBranch != null) {
                val (selectedLabelUk, branch) = matchedBranch
                val rawBranchText = buildString {
                    append(currentActiveDoc.formatClarificationBranch(selectedLabelUk, branch))
                    appendProfileNoteIfApplicable(medicalProfile)
                }
                val sanitized = safetyGatekeeper.enforceSafetyOnResponse(rawBranchText, syncedState)
                val finalState = recordBlockedAuditIfNeeded(syncedState, sanitized.detectedUnsafeTerms)
                activeProtocolId = null

                emit(
                    TriageDispatchUpdate(
                        tier = DispatchTier.TIER_3_SEMANTIC,
                        backendMode = semanticRuntime.currentBackendMode(),
                        latencyMs = elapsedMsSince(startNs),
                        confidenceScore = 1.0,
                        matchedProtocolId = currentActiveDoc.id,
                        matchedProtocolTitleUk = currentActiveDoc.titleUk,
                        isTraumaContext = currentActiveDoc.isTraumaProtocol(),
                        isOutOfDomain = false,
                        safeTextUk = sanitized.safeTextUk,
                        isStreamingComplete = true,
                        wasSafetyOverridden = sanitized.wasOverridden,
                        safetyOverrideBannerUk = sanitized.overrideBannerUk,
                        detectedUnsafeTerms = sanitized.detectedUnsafeTerms,
                        updatedClinicalState = finalState,
                        recommendedWidget = currentActiveDoc.resolvedWidget(),
                        clarifyingWidget = null,
                        alternativeProtocols = emptyList()
                    )
                )
                return@flow
            }
        }

        // === 2. TIER 1: Zero-Latency Reflex Matcher (<20 ms) ===
        val tier1Hit = tier1Matcher.match(queryUk)
        if (tier1Hit != null) {
            activeProtocolId = null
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
                    isOutOfDomain = false,
                    safeTextUk = sanitized.safeTextUk,
                    isStreamingComplete = true,
                    wasSafetyOverridden = sanitized.wasOverridden,
                    safetyOverrideBannerUk = sanitized.overrideBannerUk,
                    detectedUnsafeTerms = sanitized.detectedUnsafeTerms,
                    triggeredClinicalEvent = tier1Hit.clinicalTrigger,
                    updatedClinicalState = finalState,
                    recommendedWidget = tier1Hit.recommendedWidget,
                    clarifyingWidget = null,
                    alternativeProtocols = emptyList()
                )
            )
            return@flow
        }

        // Combine custom free-text widget replies with the active protocol context before semantic re-evaluation
        val evalQuery = if (forceLlmContextFollowUp && currentActiveDoc != null) {
            "${currentActiveDoc.titleUk}. $queryUk".trim()
        } else {
            queryUk.trim()
        }

        // === 3. ONNX SEMANTIC NEURAL SEARCH + STRICT OUT-OF-DOMAIN FILTER ===
        val semanticResult = semanticRuntime.search(evalQuery, topK = 4)
        if (semanticResult != null) {
            if (semanticResult.isOutOfDomain) {
                activeProtocolId = null
                emit(
                    buildOutOfDomainUpdate(
                        backendMode = semanticResult.backendMode,
                        latencyMs = semanticResult.latencyMs,
                        confidenceScore = semanticResult.bestMedicalScore.toDouble(),
                        syncedState = syncedState
                    )
                )
                return@flow
            }

            val matchedDoc = semanticResult.bestProtocolId?.let { documentsById[it] }
            if (matchedDoc == null) {
                activeProtocolId = null
                emit(
                    buildOutOfDomainUpdate(
                        backendMode = semanticResult.backendMode,
                        latencyMs = semanticResult.latencyMs,
                        confidenceScore = semanticResult.bestMedicalScore.toDouble(),
                        syncedState = syncedState
                    )
                )
                return@flow
            }

            val alternatives = semanticResult.alternativeProtocolIds
                .mapNotNull { (altId, score) ->
                    if (altId == matchedDoc.id) return@mapNotNull null
                    val altDoc = documentsById[altId] ?: return@mapNotNull null
                    ProtocolAlternativeOption(
                        protocolId = altDoc.id,
                        titleUk = altDoc.titleUk,
                        score = score
                    )
                }
                .take(SemanticVectorMath.MAX_ALTERNATIVES)

            emitProtocolResponse(
                doc = matchedDoc,
                tier = DispatchTier.TIER_3_SEMANTIC,
                backendMode = semanticResult.backendMode,
                latencyMs = semanticResult.latencyMs,
                confidenceScore = semanticResult.bestMedicalScore.toDouble(),
                syncedState = syncedState,
                medicalProfile = medicalProfile,
                alternativeProtocols = alternatives
            )
            return@flow
        }

        // === 4. GRACEFUL TF-IDF FALLBACK (when model_quantized.onnx is not yet sideloaded) ===
        val tier2Result = tier2Classifier.classify(evalQuery, topK = 4)
        val bestMatch = tier2Result.bestMatch
        if (bestMatch == null || !tier2Result.isConfidentMatch) {
            activeProtocolId = null
            emit(
                buildOutOfDomainUpdate(
                    backendMode = InferenceBackendMode.TFIDF_FALLBACK,
                    latencyMs = tier2Result.latencyMs,
                    confidenceScore = bestMatch?.similarityScore,
                    syncedState = syncedState
                )
            )
            return@flow
        }

        val tfidfAlternatives = tier2Result.topCandidates
            .drop(1)
            .filter { cand ->
                cand.document.id != bestMatch.document.id &&
                    cand.similarityScore >= Tier2VectorClassifier.DEFAULT_MATCH_THRESHOLD &&
                    (bestMatch.similarityScore - cand.similarityScore) <= TFIDF_ALTERNATIVE_MARGIN
            }
            .take(SemanticVectorMath.MAX_ALTERNATIVES)
            .map { cand ->
                ProtocolAlternativeOption(
                    protocolId = cand.document.id,
                    titleUk = cand.document.titleUk,
                    score = cand.similarityScore.toFloat()
                )
            }

        emitProtocolResponse(
            doc = bestMatch.document,
            tier = DispatchTier.TIER_2_VECTOR,
            backendMode = InferenceBackendMode.TFIDF_FALLBACK,
            latencyMs = tier2Result.latencyMs,
            confidenceScore = bestMatch.similarityScore,
            syncedState = syncedState,
            medicalProfile = medicalProfile,
            alternativeProtocols = tfidfAlternatives
        )
    }

    /**
     * Switches the active response cleanly to a user-chosen protocol chip, re-applying
     * [MedicationSafetyGatekeeper], updating active patient profile notes and [activeProtocolId].
     */
    fun buildUpdateForProtocolSelection(
        protocolId: String,
        currentClinicalState: CasualtyClinicalState,
        medicalProfile: MedicalProfileEntity?,
        remainingAlternatives: List<ProtocolAlternativeOption>,
        selectedScore: Double? = null
    ): TriageDispatchUpdate? {
        val doc = documentsById[protocolId] ?: return null
        val startNs = System.nanoTime()
        val syncedState = marchStateMachine.reduce(
            currentClinicalState,
            MarchEvent.SyncPatientProfile(
                allergies = medicalProfile?.allergyList().orEmpty(),
                diagnoses = medicalProfile?.diagnosisList().orEmpty()
            )
        )
        val rawProtocolUk = buildString {
            append(doc.formatUkrainianProtocol())
            appendProfileNoteIfApplicable(medicalProfile)
        }
        val sanitized = safetyGatekeeper.enforceSafetyOnResponse(rawProtocolUk, syncedState)
        val finalState = recordBlockedAuditIfNeeded(syncedState, sanitized.detectedUnsafeTerms)
        val clarifyingWidget = doc.clarificationFlow?.toWidgetSpec(doc.id)
        activeProtocolId = if (clarifyingWidget != null) doc.id else null

        val resolvedTier = if (semanticRuntime.currentBackendMode() == InferenceBackendMode.ONNX_SEMANTIC_NEURAL) {
            DispatchTier.TIER_3_SEMANTIC
        } else {
            DispatchTier.TIER_2_VECTOR
        }

        return TriageDispatchUpdate(
            tier = resolvedTier,
            backendMode = semanticRuntime.currentBackendMode(),
            latencyMs = elapsedMsSince(startNs),
            confidenceScore = selectedScore,
            matchedProtocolId = doc.id,
            matchedProtocolTitleUk = doc.titleUk,
            isTraumaContext = doc.isTraumaProtocol(),
            isOutOfDomain = false,
            safeTextUk = sanitized.safeTextUk,
            isStreamingComplete = true,
            wasSafetyOverridden = sanitized.wasOverridden,
            safetyOverrideBannerUk = sanitized.overrideBannerUk,
            detectedUnsafeTerms = sanitized.detectedUnsafeTerms,
            updatedClinicalState = finalState,
            recommendedWidget = doc.resolvedWidget(),
            clarifyingWidget = clarifyingWidget,
            alternativeProtocols = remainingAlternatives
        )
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<TriageDispatchUpdate>.emitProtocolResponse(
        doc: RagProtocolDocument,
        tier: DispatchTier,
        backendMode: InferenceBackendMode,
        latencyMs: Double,
        confidenceScore: Double,
        syncedState: CasualtyClinicalState,
        medicalProfile: MedicalProfileEntity?,
        alternativeProtocols: List<ProtocolAlternativeOption>
    ) {
        val rawProtocolUk = buildString {
            append(doc.formatUkrainianProtocol())
            appendProfileNoteIfApplicable(medicalProfile)
        }
        val sanitized = safetyGatekeeper.enforceSafetyOnResponse(rawProtocolUk, syncedState)
        val finalState = recordBlockedAuditIfNeeded(syncedState, sanitized.detectedUnsafeTerms)
        val clarifyingWidget = doc.clarificationFlow?.toWidgetSpec(doc.id)
        activeProtocolId = if (clarifyingWidget != null) doc.id else null

        emit(
            TriageDispatchUpdate(
                tier = tier,
                backendMode = backendMode,
                latencyMs = latencyMs,
                confidenceScore = confidenceScore,
                matchedProtocolId = doc.id,
                matchedProtocolTitleUk = doc.titleUk,
                isTraumaContext = doc.isTraumaProtocol(),
                isOutOfDomain = false,
                safeTextUk = sanitized.safeTextUk,
                isStreamingComplete = true,
                wasSafetyOverridden = sanitized.wasOverridden,
                safetyOverrideBannerUk = sanitized.overrideBannerUk,
                detectedUnsafeTerms = sanitized.detectedUnsafeTerms,
                updatedClinicalState = finalState,
                recommendedWidget = doc.resolvedWidget(),
                clarifyingWidget = clarifyingWidget,
                alternativeProtocols = alternativeProtocols
            )
        )
    }

    private fun buildOutOfDomainUpdate(
        backendMode: InferenceBackendMode,
        latencyMs: Double,
        confidenceScore: Double?,
        syncedState: CasualtyClinicalState
    ): TriageDispatchUpdate = TriageDispatchUpdate(
        tier = DispatchTier.OUT_OF_DOMAIN,
        backendMode = backendMode,
        latencyMs = latencyMs,
        confidenceScore = confidenceScore,
        matchedProtocolId = null,
        matchedProtocolTitleUk = null,
        isTraumaContext = false,
        isOutOfDomain = true,
        safeTextUk = OUT_OF_DOMAIN_MESSAGE_UK,
        isStreamingComplete = true,
        wasSafetyOverridden = false,
        safetyOverrideBannerUk = null,
        detectedUnsafeTerms = emptyList(),
        updatedClinicalState = syncedState,
        recommendedWidget = RecommendedWidget.NONE,
        clarifyingWidget = null,
        alternativeProtocols = emptyList()
    )

    private fun StringBuilder.appendProfileNoteIfApplicable(medicalProfile: MedicalProfileEntity?) {
        if (medicalProfile != null && (medicalProfile.allergies.isNotBlank() || medicalProfile.specialDiagnoses.isNotBlank())) {
            val notes = buildList {
                if (medicalProfile.allergies.isNotBlank()) add("алергії: ${medicalProfile.allergies}")
                if (medicalProfile.specialDiagnoses.isNotBlank()) add("діагнози: ${medicalProfile.specialDiagnoses}")
            }
            if (notes.isNotEmpty()) {
                append("\n\nВрахуйте дані вашого профілю (${notes.joinToString("; ")}).")
            }
        }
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

    private fun elapsedMsSince(startNs: Long): Double =
        (System.nanoTime() - startNs) / 1_000_000.0

    companion object {
        private const val TFIDF_ALTERNATIVE_MARGIN = 0.10
        const val OUT_OF_DOMAIN_MESSAGE_UK =
            "Я — медичний асистент Dr. AI і можу допомогти лише з питаннями першої допомоги, травм та симптомів. Опишіть, будь ласка, що саме турбує потерпілого."
    }
}
