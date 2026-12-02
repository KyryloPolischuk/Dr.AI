package com.tacmed.ai.ui.screens.assistant

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tacmed.ai.data.local.entity.CasualtyCardEntity
import com.tacmed.ai.data.local.entity.ChatHistoryCodec
import com.tacmed.ai.data.local.entity.MedicalProfileEntity
import com.tacmed.ai.data.local.entity.SavedChatMessageDto
import com.tacmed.ai.data.repository.TacMedRepository
import com.tacmed.ai.domain.ai.DispatchTier
import com.tacmed.ai.domain.ai.HybridTriageDispatcher
import com.tacmed.ai.domain.ai.InferenceBackendMode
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

data class TriageChatMessage(
    val id: Long,
    val isUser: Boolean,
    val textUk: String,
    val sourceQueryUk: String = "",
    val tier: DispatchTier? = null,
    val backendMode: InferenceBackendMode? = null,
    val latencyMs: Double? = null,
    val confidenceScore: Double? = null,
    val protocolTitleUk: String? = null,
    val isStreaming: Boolean = false,
    val wasSafetyOverridden: Boolean = false,
    val showTourniquetWidget: Boolean = false,
    val showCprWidget: Boolean = false,
    val showMarchAssessment: Boolean = false,
    val showPainAndMedicationWidget: Boolean = false,
    val showSaveCardAction: Boolean = false,
    val isCasualtyCardSaved: Boolean = false
)

data class AssistantUiState(
    val messages: List<TriageChatMessage> = emptyList(),
    val clinicalState: CasualtyClinicalState = CasualtyClinicalState(),
    val stagePrompt: MarchStagePrompt,
    val gatekeeperVerdict: GatekeeperProtocolVerdict,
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
            messages = emptyList(),
            clinicalState = initialClinicalState,
            stagePrompt = marchStateMachine.describeCurrentStage(initialClinicalState),
            gatekeeperVerdict = safetyGatekeeper.evaluateProtocol(initialClinicalState)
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
                        val synced = marchStateMachine.reduce(
                            current.clinicalState,
                            MarchEvent.SyncPatientProfile(
                                allergies = profile.allergyList(),
                                diagnoses = profile.diagnosisList()
                            )
                        )
                        current.copy(
                            activeProfile = profile,
                            clinicalState = synced,
                            stagePrompt = marchStateMachine.describeCurrentStage(synced),
                            gatekeeperVerdict = safetyGatekeeper.evaluateProtocol(synced)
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

    fun sendQuery(rawQueryUk: String) {
        val queryUk = rawQueryUk.trim()
        if (queryUk.isEmpty()) return

        activeDispatchJob?.cancel()

        val userMsg = TriageChatMessage(
            id = messageIdCounter.getAndIncrement(),
            isUser = true,
            textUk = queryUk
        )
        val assistantMsgId = messageIdCounter.getAndIncrement()
        val placeholderMsg = TriageChatMessage(
            id = assistantMsgId,
            isUser = false,
            textUk = "Аналізую симптоми…",
            sourceQueryUk = queryUk,
            isStreaming = true
        )

        val currentState = _uiState.value
        val explicitMarchRequest = isExplicitMarchTriageQuery(queryUk)
        val explicitPainOrMedsRequest = isPainOrMedicationQuery(queryUk)

        // If user explicitly requests interactive M.A.R.C.H. triage, start a clean inline FSM card immediately
        if (explicitMarchRequest) {
            val resetState = marchStateMachine.reduce(currentState.clinicalState, MarchEvent.Reset)
            val prompt = marchStateMachine.describeCurrentStage(resetState)
            val verdict = safetyGatekeeper.evaluateProtocol(resetState)
            val marchCard = TriageChatMessage(
                id = assistantMsgId,
                isUser = false,
                textUk = "Запущено покроковий протокол M.A.R.C.H. Відповідайте «Так» або «Ні» нижче — шлюз безпеки ліків та картка DD Form 1380 оновлюються автоматично.",
                sourceQueryUk = queryUk,
                tier = DispatchTier.TIER_1_REFLEX,
                latencyMs = 0.4,
                protocolTitleUk = "Протокол M.A.R.C.H.",
                isStreaming = false,
                showMarchAssessment = true,
                showPainAndMedicationWidget = false,
                showSaveCardAction = true
            )
            _uiState.update {
                it.copy(
                    messages = it.messages + userMsg + marchCard,
                    clinicalState = resetState,
                    stagePrompt = prompt,
                    gatekeeperVerdict = verdict,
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
                medicalProfile = currentState.activeProfile
            ).collect { update ->
                _uiState.update { state ->
                    val newClinical = update.updatedClinicalState
                    val showTourniquet = update.recommendedWidget == RecommendedWidget.TOURNIQUET_TIMER ||
                        update.triggeredClinicalEvent == ClinicalTrigger.MASSIVE_HEMORRHAGE
                    val showCpr = update.recommendedWidget == RecommendedWidget.CPR_METRONOME ||
                        update.triggeredClinicalEvent == ClinicalTrigger.NO_BREATHING_OR_PULSE
                    val showPainAndMeds = update.recommendedWidget == RecommendedWidget.PAIN_SLIDER ||
                        explicitPainOrMedsRequest ||
                        update.wasSafetyOverridden ||
                        newClinical.currentStage == MarchStage.PAIN_AND_MEDICATION ||
                        newClinical.currentStage == MarchStage.EVACUATION_CARD
                    val showMarch = update.triggeredClinicalEvent != null ||
                        explicitPainOrMedsRequest ||
                        update.recommendedWidget == RecommendedWidget.PAIN_SLIDER

                    val updatedMessages = state.messages.map { msg ->
                        if (msg.id == assistantMsgId) {
                            msg.copy(
                                textUk = update.safeTextUk,
                                sourceQueryUk = queryUk,
                                tier = update.tier,
                                backendMode = update.backendMode,
                                latencyMs = update.latencyMs,
                                confidenceScore = update.confidenceScore,
                                protocolTitleUk = update.matchedProtocolTitleUk,
                                isStreaming = !update.isStreamingComplete,
                                wasSafetyOverridden = update.wasSafetyOverridden,
                                showTourniquetWidget = showTourniquet,
                                showCprWidget = showCpr,
                                showMarchAssessment = showMarch,
                                showPainAndMedicationWidget = showPainAndMeds,
                                showSaveCardAction = update.isStreamingComplete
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
                        isStreaming = !update.isStreamingComplete
                    )
                }
            }
        }
    }

    fun onMarchEvent(event: MarchEvent) {
        _uiState.update { current ->
            val next = marchStateMachine.reduce(current.clinicalState, event)
            val nextPrompt = marchStateMachine.describeCurrentStage(next)
            val nextVerdict = safetyGatekeeper.evaluateProtocol(next)

            // Dynamically reveal (or reset on new triage) inline widgets on the active AI card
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
                                showPainAndMedicationWidget = false,
                                isCasualtyCardSaved = false
                            )
                        } else {
                            msg.copy(
                                showTourniquetWidget = msg.showTourniquetWidget ||
                                    (nextPrompt.recommendedWidget == RecommendedWidget.TOURNIQUET_TIMER &&
                                        next.hasMassiveHemorrhage == true),
                                showCprWidget = msg.showCprWidget ||
                                    nextPrompt.recommendedWidget == RecommendedWidget.CPR_METRONOME,
                                showPainAndMedicationWidget = msg.showPainAndMedicationWidget ||
                                    next.currentStage == MarchStage.PAIN_AND_MEDICATION ||
                                    next.currentStage == MarchStage.EVACUATION_CARD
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
                gatekeeperVerdict = nextVerdict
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

    fun saveCasualtyCardForMessage(messageId: Long) {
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
            }.joinToString(", ").ifBlank { "Пероральні препарати заблоковано Gatekeeper" }

            val mechanismSummary = targetMessage?.protocolTitleUk?.takeIf { it.isNotBlank() }
                ?: targetMessage?.sourceQueryUk?.takeIf { it.isNotBlank() }
                ?: "Екстрений тріаж Dr. AI"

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
                        showPainAndMedicationWidget = msg.showPainAndMedicationWidget
                    )
                }
            )

            val card = current.clinicalState.toCasualtyCardEntity(
                casualtyName = current.activeProfile?.fullName ?: "Поранений (неідентифікований)",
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
                    showPainAndMedicationWidget = dto.showPainAndMedicationWidget,
                    showSaveCardAction = isLastAssistant,
                    isCasualtyCardSaved = isLastAssistant
                )
            }
        } else {
            // Fallback for any saved card created before chat history persistence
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

        val currentProfile = _uiState.value.activeProfile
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
            patientAllergies = currentProfile?.allergyList().orEmpty(),
            patientDiagnoses = currentProfile?.diagnosisList().orEmpty()
        )

        _uiState.update { state ->
            state.copy(
                messages = restoredMessages,
                clinicalState = restoredClinical,
                stagePrompt = marchStateMachine.describeCurrentStage(restoredClinical),
                gatekeeperVerdict = safetyGatekeeper.evaluateProtocol(restoredClinical),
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
        _uiState.update { current ->
            val resetState = marchStateMachine.reduce(current.clinicalState, MarchEvent.Reset)
            current.copy(
                messages = emptyList(),
                clinicalState = resetState,
                stagePrompt = marchStateMachine.describeCurrentStage(resetState),
                gatekeeperVerdict = safetyGatekeeper.evaluateProtocol(resetState),
                isStreaming = false
            )
        }
    }

    private fun isExplicitMarchTriageQuery(queryUk: String): Boolean {
        return MARCH_QUERY_REGEX.containsMatchIn(queryUk)
    }

    private fun isPainOrMedicationQuery(queryUk: String): Boolean {
        return PAIN_MED_QUERY_REGEX.containsMatchIn(queryUk)
    }

    companion object {
        private val MARCH_QUERY_REGEX = Regex(
            pattern = "(?iu)(протокол\\s+m\\.?a\\.?r\\.?c\\.?h|оцінк\\p{L}*\\s+m\\.?a\\.?r\\.?c\\.?h|покроков\\p{L}*\\s+тріаж|почати\\s+m\\.?a\\.?r\\.?c\\.?h)",
        )

        private val PAIN_MED_QUERY_REGEX = Regex(
            pattern = "(?iu)(біль|болить|знебол\\p{L}*|ліки|препарат\\p{L}*|парацетамол|мелоксикам|ібупрофен|аспірин|нпзз|cwmp|ifak|пілпак)",
        )
    }
}
