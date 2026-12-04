package com.tacmed.ai.ui.screens.assistant

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tacmed.ai.data.local.entity.CasualtyCardEntity
import com.tacmed.ai.data.local.entity.ChatHistoryCodec
import com.tacmed.ai.data.local.entity.MedicalProfileEntity
import com.tacmed.ai.data.local.entity.SavedChatMessageDto
import com.tacmed.ai.data.repository.TacMedRepository
import com.tacmed.ai.domain.ai.ClarifyingWidgetSpec
import com.tacmed.ai.domain.ai.ConversationTurn
import com.tacmed.ai.domain.ai.DispatchTier
import com.tacmed.ai.domain.ai.HybridTriageDispatcher
import com.tacmed.ai.domain.ai.InferenceBackendMode
import com.tacmed.ai.domain.ai.ProtocolAlternativeOption
import com.tacmed.ai.domain.safety.CasualtyClinicalState
import com.tacmed.ai.domain.safety.ClinicalTrigger
import com.tacmed.ai.domain.safety.GatekeeperProtocolVerdict
import com.tacmed.ai.domain.safety.MarchEvent
import com.tacmed.ai.domain.safety.MarchStage
import com.tacmed.ai.domain.safety.MarchStagePrompt
import com.tacmed.ai.domain.safety.MarchStateMachine
import com.tacmed.ai.domain.safety.MedicationDecision
import com.tacmed.ai.domain.safety.MedicationSafetyGatekeeper
import com.tacmed.ai.domain.safety.RecommendedWidget
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/**
 * Controls whether Dr. AI applies the user's local Room medical passport ("Мій профіль")
 * or treats the casualty as a separate person ("Інша особа") without leaking personal data.
 */
enum class PatientContextMode(val labelUk: String) {
    OTHER_PERSON("Інша особа"),
    MY_PROFILE("Мій профіль")
}

data class TriageChatMessage(
    val id: Long,
    val isUser: Boolean,
    val textUk: String,
    val sourceQueryUk: String = "",
    val tier: DispatchTier? = null,
    val backendMode: InferenceBackendMode? = null,
    val latencyMs: Double? = null,
    val confidenceScore: Double? = null,
    val protocolId: String? = null,
    val protocolTitleUk: String? = null,
    val alternativeProtocols: List<ProtocolAlternativeOption> = emptyList(),
    val isStreaming: Boolean = false,
    val wasSafetyOverridden: Boolean = false,
    val showTourniquetWidget: Boolean = false,
    val showCprWidget: Boolean = false,
    val showMarchAssessment: Boolean = false,
    val showMedicationSafety: Boolean = false,
    val showPainSlider: Boolean = false,
    val clarifyingWidget: ClarifyingWidgetSpec? = null,
    val clarifyingAnswerSummaryUk: String? = null,
    val showSaveCardAction: Boolean = false,
    val isCasualtyCardSaved: Boolean = false
)

data class AssistantUiState(
    val patientContextMode: PatientContextMode = PatientContextMode.OTHER_PERSON,
    val messages: List<TriageChatMessage> = emptyList(),
    val clinicalState: CasualtyClinicalState = CasualtyClinicalState(),
    val stagePrompt: MarchStagePrompt,
    val gatekeeperVerdict: GatekeeperProtocolVerdict,
    val conciseSafetyGuidanceUk: String,
    val activeProfile: MedicalProfileEntity? = null,
    val casualtyCards: List<CasualtyCardEntity> = emptyList(),
    val isStreaming: Boolean = false
)

class AssistantViewModel(
    private val repository: TacMedRepository,
    private val dispatcher: HybridTriageDispatcher,
    private val marchStateMachine: MarchStateMachine,
    private val safetyGatekeeper: MedicationSafetyGatekeeper
) : ViewModel() {

    private val messageIdCounter = AtomicLong(1L)
    private var activeDispatchJob: Job? = null

    private val initialClinicalState = CasualtyClinicalState()

    private val _uiState = MutableStateFlow(
        AssistantUiState(
            patientContextMode = PatientContextMode.OTHER_PERSON,
            messages = emptyList(),
            clinicalState = initialClinicalState,
            stagePrompt = marchStateMachine.describeCurrentStage(initialClinicalState),
            gatekeeperVerdict = safetyGatekeeper.evaluateProtocol(initialClinicalState),
            conciseSafetyGuidanceUk = safetyGatekeeper.buildConciseGuidanceUk(initialClinicalState)
        )
    )
    val uiState: StateFlow<AssistantUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.getProfileOrDefault()
        }
        viewModelScope.launch {
            repository.observeProfile().collect { profile ->
                if (profile != null) {
                    _uiState.update { current ->
                        val synced = syncStateForContextMode(
                            state = current.clinicalState,
                            mode = current.patientContextMode,
                            profile = profile
                        )
                        current.copy(
                            activeProfile = profile,
                            clinicalState = synced,
                            stagePrompt = marchStateMachine.describeCurrentStage(synced),
                            gatekeeperVerdict = safetyGatekeeper.evaluateProtocol(synced),
                            conciseSafetyGuidanceUk = safetyGatekeeper.buildConciseGuidanceUk(synced)
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            repository.observeCasualtyCards().collect { cards ->
                _uiState.update { it.copy(casualtyCards = cards) }
            }
        }
    }

    /**
     * Switches active patient context between "Інша особа" (default, isolated from personal profile)
     * and "Мій профіль" (uses personal allergies & diagnoses when clinically relevant).
     */
    fun selectPatientContext(mode: PatientContextMode) {
        _uiState.update { current ->
            if (current.patientContextMode == mode) return@update current
            val synced = syncStateForContextMode(
                state = current.clinicalState,
                mode = mode,
                profile = current.activeProfile
            )
            current.copy(
                patientContextMode = mode,
                clinicalState = synced,
                stagePrompt = marchStateMachine.describeCurrentStage(synced),
                gatekeeperVerdict = safetyGatekeeper.evaluateProtocol(synced),
                conciseSafetyGuidanceUk = safetyGatekeeper.buildConciseGuidanceUk(synced)
            )
        }
    }

    fun sendQuery(
        rawQueryUk: String,
        forceLlmContextFollowUp: Boolean = false
    ) {
        val queryUk = rawQueryUk.trim()
        if (queryUk.isEmpty()) return

        activeDispatchJob?.cancel()

        val currentState = _uiState.value
        val recentHistory = currentState.messages
            .filter { !it.isStreaming && it.textUk.isNotBlank() }
            .takeLast(6)
            .map { ConversationTurn(isUser = it.isUser, textUk = it.textUk) }

        val userMsg = TriageChatMessage(
            id = messageIdCounter.getAndIncrement(),
            isUser = true,
            textUk = queryUk
        )
        val assistantMsgId = messageIdCounter.getAndIncrement()
        val placeholderMsg = TriageChatMessage(
            id = assistantMsgId,
            isUser = false,
            textUk = "Оцінюю симптоми…",
            sourceQueryUk = queryUk,
            isStreaming = true
        )

        val effectiveProfile = effectiveProfileFor(currentState)
        val explicitMarchRequest = !forceLlmContextFollowUp && isExplicitMarchTriageQuery(queryUk)
        val explicitMedicationRequest = isExplicitMedicationQuery(queryUk)

        if (explicitMarchRequest) {
            val resetState = syncStateForContextMode(
                state = marchStateMachine.reduce(currentState.clinicalState, MarchEvent.Reset),
                mode = currentState.patientContextMode,
                profile = currentState.activeProfile
            )
            val prompt = marchStateMachine.describeCurrentStage(resetState)
            val verdict = safetyGatekeeper.evaluateProtocol(resetState)
            val marchCard = TriageChatMessage(
                id = assistantMsgId,
                isUser = false,
                textUk = "Починаємо покрокову оцінку травми за протоколом M.A.R.C.H. Відповідайте «Так» або «Ні» нижче.",
                sourceQueryUk = queryUk,
                tier = DispatchTier.TIER_1_REFLEX,
                latencyMs = 0.3,
                protocolTitleUk = "Протокол M.A.R.C.H.",
                isStreaming = false,
                showMarchAssessment = true,
                showMedicationSafety = false,
                showPainSlider = false,
                showSaveCardAction = true
            )
            _uiState.update {
                it.copy(
                    messages = it.messages + userMsg + marchCard,
                    clinicalState = resetState,
                    stagePrompt = prompt,
                    gatekeeperVerdict = verdict,
                    conciseSafetyGuidanceUk = safetyGatekeeper.buildConciseGuidanceUk(resetState),
                    isStreaming = false
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                messages = it.messages + userMsg + placeholderMsg,
                isStreaming = true
            )
        }

        activeDispatchJob = viewModelScope.launch {
            dispatcher.dispatch(
                queryUk = queryUk,
                currentClinicalState = currentState.clinicalState,
                medicalProfile = effectiveProfile,
                conversationHistory = recentHistory,
                forceLlmContextFollowUp = forceLlmContextFollowUp
            ).collect { update ->
                _uiState.update { state ->
                    val newClinical = update.updatedClinicalState
                    val isOod = update.isOutOfDomain

                    val showTourniquet = !isOod && (
                        update.recommendedWidget == RecommendedWidget.TOURNIQUET_TIMER ||
                            update.triggeredClinicalEvent == ClinicalTrigger.MASSIVE_HEMORRHAGE
                        )
                    val showCpr = !isOod && (
                        update.recommendedWidget == RecommendedWidget.CPR_METRONOME ||
                            update.triggeredClinicalEvent == ClinicalTrigger.NO_BREATHING_OR_PULSE
                        )

                    // Launch M.A.R.C.H. ONLY for trauma / bleeding / airway / breathing / shock — NEVER for OOD or everyday symptoms
                    val showMarch = !isOod && (
                        update.triggeredClinicalEvent != null ||
                            (update.isTraumaContext && update.matchedProtocolId in TRAUMA_MARCH_PROTOCOL_IDS)
                        )

                    // Contextual Medication Safety Gatekeeper UI: ONLY when meds asked, M.A.R.C.H. pain stage, or override fired (never on OOD)
                    val showMedSafety = !isOod && (
                        explicitMedicationRequest ||
                            update.wasSafetyOverridden ||
                            newClinical.currentStage == MarchStage.PAIN_AND_MEDICATION
                        )

                    val showPainSlider = !isOod && (
                        (update.recommendedWidget == RecommendedWidget.PAIN_SLIDER && update.isTraumaContext) ||
                            newClinical.currentStage == MarchStage.PAIN_AND_MEDICATION
                        )

                    val updatedMessages = state.messages.map { msg ->
                        if (msg.id == assistantMsgId) {
                            // Keep placeholder text until the first real streamed token arrives, then render tokens live
                            val displayedTextUk = if (!update.isStreamingComplete && update.safeTextUk.isBlank()) {
                                msg.textUk
                            } else {
                                update.safeTextUk
                            }
                            msg.copy(
                                textUk = displayedTextUk,
                                sourceQueryUk = queryUk,
                                tier = update.tier,
                                backendMode = update.backendMode,
                                latencyMs = update.latencyMs,
                                confidenceScore = update.confidenceScore,
                                protocolId = update.matchedProtocolId,
                                protocolTitleUk = update.matchedProtocolTitleUk,
                                alternativeProtocols = if (!isOod && update.isStreamingComplete) update.alternativeProtocols else emptyList(),
                                isStreaming = !update.isStreamingComplete,
                                wasSafetyOverridden = update.wasSafetyOverridden,
                                showTourniquetWidget = showTourniquet,
                                showCprWidget = showCpr,
                                showMarchAssessment = showMarch,
                                showMedicationSafety = showMedSafety,
                                showPainSlider = showPainSlider,
                                clarifyingWidget = if (!isOod && update.isStreamingComplete) update.clarifyingWidget else null,
                                showSaveCardAction = !isOod && update.isStreamingComplete
                            )
                        } else {
                            msg
                        }
                    }

                    state.copy(
                        messages = updatedMessages,
                        clinicalState = newClinical,
                        stagePrompt = marchStateMachine.describeCurrentStage(newClinical),
                        gatekeeperVerdict = safetyGatekeeper.evaluateProtocol(newClinical),
                        conciseSafetyGuidanceUk = safetyGatekeeper.buildConciseGuidanceUk(newClinical),
                        isStreaming = !update.isStreamingComplete
                    )
                }
            }
        }
    }

    /**
     * Universal handler for ANY clarifying widget interaction (choice button, slider, or custom text):
     * collapses the widget into a confirmed pill, appends the answer to the dialogue, and dispatches
     * the full recent conversation history (last 6 turns) to HybridTriageDispatcher -> Tier3LocalLlmEngine.
     */
    fun submitClarification(
        sourceMessageId: Long,
        selectionUk: String,
        isSliderValue: Boolean = false
    ) {
        val cleanSelection = selectionUk.trim()
        if (cleanSelection.isEmpty()) return

        val confirmedSummary = if (isSliderValue) {
            "Підтверджено: $cleanSelection"
        } else {
            "Обрано: $cleanSelection"
        }

        _uiState.update { current ->
            current.copy(
                messages = current.messages.map { msg ->
                    if (msg.id == sourceMessageId) {
                        msg.copy(clarifyingAnswerSummaryUk = confirmedSummary)
                    } else {
                        msg
                    }
                }
            )
        }

        sendQuery(
            rawQueryUk = cleanSelection,
            forceLlmContextFollowUp = true
        )
    }

    /**
     * Switches a Dr. AI response card in-place to an alternative matching protocol chip,
     * refreshing steps, medication safety checks, active clarifying widget, and conversation context.
     */
    fun switchMessageProtocol(messageId: Long, targetProtocolId: String) {
        val currentState = _uiState.value
        val targetMsg = currentState.messages.firstOrNull { it.id == messageId && !it.isUser } ?: return
        if (targetMsg.protocolId == targetProtocolId) return

        val allOptions = buildList {
            val currentId = targetMsg.protocolId
            val currentTitle = targetMsg.protocolTitleUk
            if (!currentId.isNullOrBlank() && !currentTitle.isNullOrBlank()) {
                add(
                    ProtocolAlternativeOption(
                        protocolId = currentId,
                        titleUk = currentTitle,
                        score = (targetMsg.confidenceScore ?: 1.0).toFloat()
                    )
                )
            }
            addAll(targetMsg.alternativeProtocols)
        }.distinctBy { it.protocolId }

        val targetScore = allOptions.firstOrNull { it.protocolId == targetProtocolId }?.score?.toDouble()
        val remainingAlternatives = allOptions.filter { it.protocolId != targetProtocolId }

        val update = dispatcher.buildUpdateForProtocolSelection(
            protocolId = targetProtocolId,
            currentClinicalState = currentState.clinicalState,
            medicalProfile = effectiveProfileFor(currentState),
            remainingAlternatives = remainingAlternatives,
            selectedScore = targetScore
        ) ?: return

        _uiState.update { state ->
            val newClinical = update.updatedClinicalState
            val explicitMedicationRequest = isExplicitMedicationQuery(targetMsg.sourceQueryUk)
            val showTourniquet = update.recommendedWidget == RecommendedWidget.TOURNIQUET_TIMER
            val showCpr = update.recommendedWidget == RecommendedWidget.CPR_METRONOME
            val showMarch = update.isTraumaContext && update.matchedProtocolId in TRAUMA_MARCH_PROTOCOL_IDS
            val showMedSafety = explicitMedicationRequest ||
                update.wasSafetyOverridden ||
                newClinical.currentStage == MarchStage.PAIN_AND_MEDICATION
            val showPainSlider = (update.recommendedWidget == RecommendedWidget.PAIN_SLIDER && update.isTraumaContext) ||
                newClinical.currentStage == MarchStage.PAIN_AND_MEDICATION

            state.copy(
                messages = state.messages.map { msg ->
                    if (msg.id == messageId) {
                        msg.copy(
                            textUk = update.safeTextUk,
                            tier = update.tier,
                            backendMode = update.backendMode,
                            latencyMs = update.latencyMs,
                            confidenceScore = update.confidenceScore,
                            protocolId = update.matchedProtocolId,
                            protocolTitleUk = update.matchedProtocolTitleUk,
                            alternativeProtocols = update.alternativeProtocols,
                            wasSafetyOverridden = update.wasSafetyOverridden,
                            showTourniquetWidget = showTourniquet,
                            showCprWidget = showCpr,
                            showMarchAssessment = showMarch,
                            showMedicationSafety = showMedSafety,
                            showPainSlider = showPainSlider,
                            clarifyingWidget = update.clarifyingWidget,
                            clarifyingAnswerSummaryUk = null,
                            isCasualtyCardSaved = false
                        )
                    } else {
                        msg
                    }
                },
                clinicalState = newClinical,
                stagePrompt = marchStateMachine.describeCurrentStage(newClinical),
                gatekeeperVerdict = safetyGatekeeper.evaluateProtocol(newClinical),
                conciseSafetyGuidanceUk = safetyGatekeeper.buildConciseGuidanceUk(newClinical)
            )
        }
    }

    fun onMarchEvent(event: MarchEvent) {
        _uiState.update { current ->
            val next = marchStateMachine.reduce(current.clinicalState, event)
            val nextPrompt = marchStateMachine.describeCurrentStage(next)
            val nextVerdict = safetyGatekeeper.evaluateProtocol(next)

            val startedFreshTriage = event is MarchEvent.Reset ||
                (current.clinicalState.currentStage == MarchStage.EVACUATION_CARD &&
                    event is MarchEvent.AnswerBinary && event.answerYes)

            val latestAssistantId = current.messages.lastOrNull { !it.isUser }?.id
            val updatedMessages = if (latestAssistantId != null) {
                current.messages.map { msg ->
                    if (msg.id == latestAssistantId) {
                        if (startedFreshTriage) {
                            msg.copy(
                                showTourniquetWidget = false,
                                showCprWidget = false,
                                showMedicationSafety = false,
                                showPainSlider = false,
                                isCasualtyCardSaved = false
                            )
                        } else {
                            val reachedPainStage = next.currentStage == MarchStage.PAIN_AND_MEDICATION
                            msg.copy(
                                showTourniquetWidget = msg.showTourniquetWidget ||
                                    (nextPrompt.recommendedWidget == RecommendedWidget.TOURNIQUET_TIMER &&
                                        next.hasMassiveHemorrhage == true),
                                showCprWidget = msg.showCprWidget ||
                                    nextPrompt.recommendedWidget == RecommendedWidget.CPR_METRONOME,
                                showMedicationSafety = msg.showMedicationSafety || reachedPainStage,
                                showPainSlider = msg.showPainSlider || reachedPainStage
                            )
                        }
                    } else {
                        msg
                    }
                }
            } else {
                current.messages
            }

            current.copy(
                messages = updatedMessages,
                clinicalState = next,
                stagePrompt = nextPrompt,
                gatekeeperVerdict = nextVerdict,
                conciseSafetyGuidanceUk = safetyGatekeeper.buildConciseGuidanceUk(next)
            )
        }
    }

    fun recordTourniquetApplied(locationUk: String, appliedAtEpochMs: Long) {
        onMarchEvent(
            MarchEvent.MarkBleedingControlled(
                tourniquetUsed = true,
                location = locationUk,
                timestampMs = appliedAtEpochMs
            )
        )
    }

    fun recordCprCycles(cycles: Int) {
        onMarchEvent(MarchEvent.RecordCprCycles(cycles))
    }

    fun saveCasualtyCardForMessage(
        messageId: Long,
        customCasualtyName: String? = null
    ) {
        viewModelScope.launch {
            val current = _uiState.value
            val targetMessage = current.messages.firstOrNull { it.id == messageId }
            val verdict = current.gatekeeperVerdict
            val permittedMeds = buildList {
                if (verdict.cwmpParacetamol.decision == MedicationDecision.PERMITTED) {
                    add("Парацетамол 1000 мг (CWMP)")
                }
                if (verdict.cwmpMeloxicam.decision == MedicationDecision.PERMITTED) {
                    add("Мелоксикам 15 мг (CWMP)")
                }
            }.joinToString(", ").ifBlank { "Не призначались / потребує оцінки" }

            val mechanismSummary = targetMessage?.protocolTitleUk?.takeIf { it.isNotBlank() }
                ?: targetMessage?.sourceQueryUk?.takeIf { it.isNotBlank() }
                ?: "Консультація Dr. AI"

            val combinedNotes = buildList {
                targetMessage?.sourceQueryUk?.takeIf { it.isNotBlank() }?.let { add("Симптоми: $it") }
                if (current.clinicalState.interventionsLog.isNotEmpty()) {
                    add(current.clinicalState.interventionsLog.joinToString("; "))
                }
            }.joinToString("\n")

            val serializedHistory = ChatHistoryCodec.encode(
                current.messages.map { msg ->
                    SavedChatMessageDto(
                        isUser = msg.isUser,
                        textUk = msg.textUk,
                        sourceQueryUk = msg.sourceQueryUk,
                        tierName = msg.tier?.name,
                        latencyMs = msg.latencyMs,
                        protocolTitleUk = msg.protocolTitleUk,
                        wasSafetyOverridden = msg.wasSafetyOverridden,
                        showTourniquetWidget = msg.showTourniquetWidget,
                        showCprWidget = msg.showCprWidget,
                        showMarchAssessment = msg.showMarchAssessment,
                        showPainAndMedicationWidget = msg.showMedicationSafety
                    )
                }
            )

            // Strictly isolate personal profile name when in "Інша особа" mode
            val resolvedName = when (current.patientContextMode) {
                PatientContextMode.MY_PROFILE -> current.activeProfile?.fullName ?: "Мій профіль"
                PatientContextMode.OTHER_PERSON -> customCasualtyName
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: "Невідомий поранений"
            }

            val card = current.clinicalState.toCasualtyCardEntity(
                casualtyName = resolvedName,
                mechanismOfInjury = mechanismSummary,
                medicationsAdministered = permittedMeds,
                notes = combinedNotes,
                chatHistoryJson = serializedHistory
            )
            repository.saveCasualtyCard(card)

            _uiState.update { state ->
                state.copy(
                    messages = state.messages.map { msg ->
                        if (msg.id == messageId) msg.copy(isCasualtyCardSaved = true) else msg
                    }
                )
            }
        }
    }

    /**
     * Restores a saved triage conversation from a DD Form 1380 card into the Assistant stream
     * so the user can review the entire AI dialogue or continue asking follow-up questions.
     */
    fun loadSavedSession(card: CasualtyCardEntity) {
        activeDispatchJob?.cancel()
        dispatcher.resetActiveProtocol()
        val decoded = ChatHistoryCodec.decode(card.chatHistoryJson)

        val restoredMessages = if (decoded.isNotEmpty()) {
            decoded.mapIndexed { idx, dto ->
                val isLastAssistant = !dto.isUser && idx == decoded.indexOfLast { !it.isUser }
                TriageChatMessage(
                    id = messageIdCounter.getAndIncrement(),
                    isUser = dto.isUser,
                    textUk = dto.textUk,
                    sourceQueryUk = dto.sourceQueryUk,
                    tier = dto.tierName?.let { name -> runCatching { DispatchTier.valueOf(name) }.getOrNull() },
                    latencyMs = dto.latencyMs,
                    protocolTitleUk = dto.protocolTitleUk,
                    isStreaming = false,
                    wasSafetyOverridden = dto.wasSafetyOverridden,
                    showTourniquetWidget = dto.showTourniquetWidget,
                    showCprWidget = dto.showCprWidget,
                    showMarchAssessment = dto.showMarchAssessment,
                    showMedicationSafety = dto.showPainAndMedicationWidget,
                    showPainSlider = dto.showPainAndMedicationWidget,
                    showSaveCardAction = isLastAssistant,
                    isCasualtyCardSaved = isLastAssistant
                )
            }
        } else {
            listOf(
                TriageChatMessage(
                    id = messageIdCounter.getAndIncrement(),
                    isUser = true,
                    textUk = card.mechanismOfInjury
                ),
                TriageChatMessage(
                    id = messageIdCounter.getAndIncrement(),
                    isUser = false,
                    textUk = buildString {
                        append("Збережена картка пораненого ${card.battleRosterNumber} (${card.casualtyName})\n\n")
                        append("• Етап M.A.R.C.H.: ${card.marchStageReached}\n")
                        append("• Свідомість (AVPU): ${card.avpuLevel}\n")
                        append("• Біль: ${card.painScore}/10\n")
                        if (card.medicationsAdministered.isNotBlank()) {
                            append("• Препарати: ${card.medicationsAdministered}\n")
                        }
                        if (card.notes.isNotBlank()) {
                            append("\nЖурнал втручань:\n${card.notes}")
                        }
                    },
                    protocolTitleUk = card.mechanismOfInjury,
                    showSaveCardAction = true,
                    isCasualtyCardSaved = true
                )
            )
        }

        val currentMode = _uiState.value.patientContextMode
        val effectiveProfile = effectiveProfileFor(_uiState.value)
        val restoredClinical = CasualtyClinicalState(
            hasMassiveHemorrhage = card.activeHemorrhage,
            isBleedingControlled = card.tourniquetApplied || !card.activeHemorrhage,
            tourniquetApplied = card.tourniquetApplied,
            tourniquetLocation = card.tourniquetLocation,
            tourniquetAppliedAtEpochMs = card.tourniquetAppliedAtEpochMs,
            isConscious = card.avpuLevel.startsWith("A"),
            hasPenetratingTorsoTrauma = card.penetratingTorsoTrauma,
            chestSealApplied = card.chestSealApplied,
            painScore = card.painScore,
            cprCyclesCompleted = card.cprCyclesCompleted,
            patientAllergies = if (currentMode == PatientContextMode.MY_PROFILE) {
                effectiveProfile?.allergyList().orEmpty()
            } else {
                emptyList()
            },
            patientDiagnoses = if (currentMode == PatientContextMode.MY_PROFILE) {
                effectiveProfile?.diagnosisList().orEmpty()
            } else {
                emptyList()
            }
        )

        _uiState.update { state ->
            state.copy(
                messages = restoredMessages,
                clinicalState = restoredClinical,
                stagePrompt = marchStateMachine.describeCurrentStage(restoredClinical),
                gatekeeperVerdict = safetyGatekeeper.evaluateProtocol(restoredClinical),
                conciseSafetyGuidanceUk = safetyGatekeeper.buildConciseGuidanceUk(restoredClinical),
                isStreaming = false
            )
        }
    }

    fun deleteCasualtyCard(cardId: Long) {
        viewModelScope.launch {
            repository.deleteCasualtyCard(cardId)
        }
    }

    fun resetConversation() {
        activeDispatchJob?.cancel()
        dispatcher.resetActiveProtocol()
        _uiState.update { current ->
            val resetState = syncStateForContextMode(
                state = marchStateMachine.reduce(current.clinicalState, MarchEvent.Reset)
                    .copy(activeFeedbackUk = null),
                mode = current.patientContextMode,
                profile = current.activeProfile
            )
            current.copy(
                messages = emptyList(),
                clinicalState = resetState,
                stagePrompt = marchStateMachine.describeCurrentStage(resetState),
                gatekeeperVerdict = safetyGatekeeper.evaluateProtocol(resetState),
                conciseSafetyGuidanceUk = safetyGatekeeper.buildConciseGuidanceUk(resetState),
                isStreaming = false
            )
        }
    }

    private fun effectiveProfileFor(state: AssistantUiState): MedicalProfileEntity? =
        if (state.patientContextMode == PatientContextMode.MY_PROFILE) state.activeProfile else null

    private fun syncStateForContextMode(
        state: CasualtyClinicalState,
        mode: PatientContextMode,
        profile: MedicalProfileEntity?
    ): CasualtyClinicalState {
        return if (mode == PatientContextMode.MY_PROFILE && profile != null) {
            marchStateMachine.reduce(
                state,
                MarchEvent.SyncPatientProfile(
                    allergies = profile.allergyList(),
                    diagnoses = profile.diagnosisList()
                )
            )
        } else {
            marchStateMachine.reduce(
                state,
                MarchEvent.SyncPatientProfile(
                    allergies = emptyList(),
                    diagnoses = emptyList()
                )
            )
        }
    }

    private fun isExplicitMarchTriageQuery(queryUk: String): Boolean =
        MARCH_QUERY_REGEX.containsMatchIn(queryUk)

    internal fun isExplicitMedicationQuery(queryUk: String): Boolean =
        EXPLICIT_MEDICATION_REGEX.containsMatchIn(queryUk)

    companion object {
        private val TRAUMA_MARCH_PROTOCOL_IDS = setOf(
            "tccc_massive_hemorrhage_tourniquet",
            "tccc_junctional_wound_packing",
            "tccc_airway_management",
            "tccc_pneumothorax_chest_seal",
            "tccc_cpr_cardiac_arrest",
            "tccc_hemorrhagic_shock",
            "tccc_abdominal_evisceration",
            "tccc_traumatic_amputation",
            "tccc_crush_syndrome",
            "tccc_spinal_neck_injury",
            "urgent_drowning_rescue",
            "urgent_electric_shock"
        )

        private val MARCH_QUERY_REGEX = Regex(
            pattern = "(?iu)(протокол\\s+m\\.?a\\.?r\\.?c\\.?h|оцінк\\p{L}*\\s+m\\.?a\\.?r\\.?c\\.?h|покроков\\p{L}*\\s+тріаж|почати\\s+m\\.?a\\.?r\\.?c\\.?h)"
        )

        // Strict medication keywords so non-medication queries never dump the medication safety card
        private val EXPLICIT_MEDICATION_REGEX = Regex(
            pattern = "(?iu)(які\\s+ліки|знебол\\p{L}*|ліки|препарат\\p{L}*|таблетк\\p{L}*|випити\\s+від\\s+болю|парацетамол\\p{L}*|мелоксикам\\p{L}*|ібупрофен\\p{L}*|аспірин\\p{L}*|нпзз|cwmp|ifak|пілпак)"
        )
    }
}
