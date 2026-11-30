package com.tacmed.ai.ui.screens.assistant

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tacmed.ai.data.local.entity.CasualtyCardEntity
import com.tacmed.ai.data.local.entity.MedicalProfileEntity
import com.tacmed.ai.data.repository.TacMedRepository
import com.tacmed.ai.domain.ai.DispatchTier
import com.tacmed.ai.domain.ai.HybridTriageDispatcher
import com.tacmed.ai.domain.ai.InferenceBackendMode
import com.tacmed.ai.domain.safety.CasualtyClinicalState
import com.tacmed.ai.domain.safety.GatekeeperProtocolVerdict
import com.tacmed.ai.domain.safety.MarchEvent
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

enum class AssistantSubTab(val labelUk: String) {
    CHAT("ШІ-Тріаж"),
    MARCH_FLOW("M.A.R.C.H."),
    TOOLS("Інструменти")
}

data class TriageChatMessage(
    val id: Long,
    val isUser: Boolean,
    val textUk: String,
    val tier: DispatchTier? = null,
    val backendMode: InferenceBackendMode? = null,
    val latencyMs: Double? = null,
    val confidenceScore: Double? = null,
    val protocolTitleUk: String? = null,
    val isStreaming: Boolean = false,
    val wasSafetyOverridden: Boolean = false,
    val recommendedWidget: RecommendedWidget = RecommendedWidget.NONE
)

data class AssistantUiState(
    val activeSubTab: AssistantSubTab = AssistantSubTab.CHAT,
    val messages: List<TriageChatMessage> = emptyList(),
    val clinicalState: CasualtyClinicalState = CasualtyClinicalState(),
    val stagePrompt: MarchStagePrompt,
    val gatekeeperVerdict: GatekeeperProtocolVerdict,
    val activeProfile: MedicalProfileEntity? = null,
    val casualtyCards: List<CasualtyCardEntity> = emptyList(),
    val isStreaming: Boolean = false,
    val lastSavedCardBannerUk: String? = null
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
            messages = listOf(
                TriageChatMessage(
                    id = messageIdCounter.getAndIncrement(),
                    isUser = false,
                    textUk = "Вітаю! Я — ТакМед ШІ, 100% офлайн-асистент тактичної медицини (TCCC).\n\n" +
                        "Опишіть симптоми або оберіть швидкий тригер нижче:\n" +
                        "• Рівень 1 (<20 мс) — миттєві рефлекси при кровотечі, зупинці дихання чи пневмотораксі.\n" +
                        "• Рівень 2 — локальний векторний пошук по 12 українських протоколах TCCC.\n" +
                        "• Рівень 3 — локальний ШІ / RAG-синтез із обов'язковим контролем MedicationSafetyGatekeeper."
                )
            ),
            clinicalState = initialClinicalState,
            stagePrompt = marchStateMachine.describeCurrentStage(initialClinicalState),
            gatekeeperVerdict = safetyGatekeeper.evaluateProtocol(initialClinicalState)
        )
    )
    val uiState: StateFlow<AssistantUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            // Ensure initial mock profile is seeded on first launch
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

    fun selectSubTab(tab: AssistantSubTab) {
        _uiState.update { it.copy(activeSubTab = tab) }
    }

    fun openRecommendedWidget(widget: RecommendedWidget) {
        val targetTab = when (widget) {
            RecommendedWidget.TOURNIQUET_TIMER,
            RecommendedWidget.CPR_METRONOME -> AssistantSubTab.TOOLS
            RecommendedWidget.PAIN_SLIDER,
            RecommendedWidget.DD1380_SUMMARY -> AssistantSubTab.MARCH_FLOW
            RecommendedWidget.NONE -> AssistantSubTab.MARCH_FLOW
        }
        _uiState.update { it.copy(activeSubTab = targetTab) }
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
            textUk = "Аналізую запит офлайн...",
            isStreaming = true
        )

        val currentState = _uiState.value
        _uiState.update {
            it.copy(
                messages = it.messages + userMsg + placeholderMsg,
                isStreaming = true,
                lastSavedCardBannerUk = null
            )
        }

        activeDispatchJob = viewModelScope.launch {
            dispatcher.dispatch(
                queryUk = queryUk,
                currentClinicalState = currentState.clinicalState,
                medicalProfile = currentState.activeProfile
            ).collect { update ->
                _uiState.update { state ->
                    val updatedMessages = state.messages.map { msg ->
                        if (msg.id == assistantMsgId) {
                            msg.copy(
                                textUk = update.safeTextUk,
                                tier = update.tier,
                                backendMode = update.backendMode,
                                latencyMs = update.latencyMs,
                                confidenceScore = update.confidenceScore,
                                protocolTitleUk = update.matchedProtocolTitleUk,
                                isStreaming = !update.isStreamingComplete,
                                wasSafetyOverridden = update.wasSafetyOverridden,
                                recommendedWidget = update.recommendedWidget
                            )
                        } else {
                            msg
                        }
                    }
                    val newClinical = update.updatedClinicalState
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
            current.copy(
                clinicalState = next,
                stagePrompt = marchStateMachine.describeCurrentStage(next),
                gatekeeperVerdict = safetyGatekeeper.evaluateProtocol(next),
                lastSavedCardBannerUk = null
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

    fun saveCurrentCasualtyCard() {
        viewModelScope.launch {
            val current = _uiState.value
            val verdict = current.gatekeeperVerdict
            val permittedMeds = buildList {
                if (verdict.cwmpParacetamol.decision == MedicationDecision.PERMITTED) {
                    add("Парацетамол 1000 мг (CWMP)")
                }
                if (verdict.cwmpMeloxicam.decision == MedicationDecision.PERMITTED) {
                    add("Мелоксикам 15 мг (CWMP)")
                }
            }.joinToString(", ").ifBlank { "Пероральні препарати заблоковано Gatekeeper" }

            val card = current.clinicalState.toCasualtyCardEntity(
                casualtyName = current.activeProfile?.fullName ?: "Поранений (неідентифікований)",
                medicationsAdministered = permittedMeds
            )
            val savedId = repository.saveCasualtyCard(card)
            _uiState.update {
                it.copy(
                    lastSavedCardBannerUk = "✅ Картку пораненого DD Form 1380 #$savedId збережено локально у Room."
                )
            }
        }
    }

    fun deleteCasualtyCard(cardId: Long) {
        viewModelScope.launch {
            repository.deleteCasualtyCard(cardId)
        }
    }
}
