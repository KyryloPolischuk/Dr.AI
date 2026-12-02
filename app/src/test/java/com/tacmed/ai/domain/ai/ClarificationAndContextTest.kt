package com.tacmed.ai.domain.ai

import com.tacmed.ai.data.local.entity.MedicalProfileEntity
import com.tacmed.ai.domain.safety.CasualtyClinicalState
import com.tacmed.ai.domain.safety.MarchEvent
import com.tacmed.ai.domain.safety.MarchStage
import com.tacmed.ai.domain.safety.MarchStateMachine
import com.tacmed.ai.domain.safety.MedicationSafetyGatekeeper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class ClarificationAndContextTest {

    private lateinit var documents: List<RagProtocolDocument>
    private lateinit var fsm: MarchStateMachine
    private lateinit var gatekeeper: MedicationSafetyGatekeeper
    private lateinit var mockProfile: MedicalProfileEntity

    @Before
    fun setUp() {
        val ragFile = listOf(
            File("src/main/assets/rag/tccc_knowledge_uk.json"),
            File("app/src/main/assets/rag/tccc_knowledge_uk.json")
        ).first { it.exists() }

        documents = RagKnowledgeLoader.parseJson(ragFile.readText(Charsets.UTF_8))
        fsm = MarchStateMachine()
        gatekeeper = MedicationSafetyGatekeeper()
        mockProfile = MedicalProfileEntity.defaultMockProfile(nowMs = 1_750_000_000_000L)
    }

    @Test
    fun widgetTagParser_parsesChoiceWidgetAndStripsRawTagsFromDisplayedText() {
        val raw = """
            Оцініть супутні симптоми, щоб підібрати точний план дій.
            1. Забезпечте спокій.
            2. Пийте воду маленькими ковтками.

            [WIDGET_TITLE]: Що саме супроводжує біль у коліні?
            [WIDGET_OPTIONS]: Набряк суглоба | Був удар або падіння | Біль при ходьбі | Підвищена температура
        """.trimIndent()

        val parsed = LlmWidgetTagParser.parse(raw)

        assertFalse(parsed.cleanTextUk.contains("[WIDGET_TITLE]"))
        assertFalse(parsed.cleanTextUk.contains("[WIDGET_OPTIONS]"))
        assertTrue(parsed.cleanTextUk.contains("Забезпечте спокій."))

        val choice = parsed.widget as? ClarifyingWidgetSpec.ChoiceQuiz
        assertNotNull("Expected ChoiceQuiz widget", choice)
        assertEquals("Що саме супроводжує біль у коліні?", choice!!.promptUk)
        assertEquals(4, choice.optionsUk.size)
        assertEquals("Набряк суглоба", choice.optionsUk[0])
        assertTrue(choice.allowCustomInput)
    }

    @Test
    fun widgetTagParser_parsesSliderWidgetWithDecimalsAndUnit() {
        val raw = """
            Вкажіть поточну температуру тіла для точних рекомендацій.
            [WIDGET_SLIDER]: Температура тіла | 36.0 | 41.0 | °C
        """.trimIndent()

        val parsed = LlmWidgetTagParser.parse(raw)

        assertFalse(parsed.cleanTextUk.contains("[WIDGET_SLIDER]"))
        val slider = parsed.widget as? ClarifyingWidgetSpec.ScaleSlider
        assertNotNull("Expected ScaleSlider widget", slider)
        assertEquals("Температура тіла", slider!!.promptUk)
        assertEquals(36.0f, slider.minValue, 0.01f)
        assertEquals(41.0f, slider.maxValue, 0.01f)
        assertEquals(0.1f, slider.stepSize, 0.01f)
        assertEquals(1, slider.decimals)
        assertEquals("°C", slider.unitUk)
    }

    @Test
    fun widgetTagParser_returnsNullWidgetWhenNoTagsPresentAndHidesPartialStreamingTags() {
        val plain = "1. Прикладіть холод через тканину на 15 хвилин.\n2. Забезпечте спокій."
        val parsed = LlmWidgetTagParser.parse(plain)
        assertEquals(plain, parsed.cleanTextUk)
        assertNull(parsed.widget)

        val partialStream = "Ось перші кроки.\n[WIDGET_TIT"
        assertEquals("Ось перші кроки.", LlmWidgetTagParser.stripForStreaming(partialStream))
    }

    @Test
    fun multiTurnSliderReply_passesFullConversationHistoryToLlmWithoutHardcodedDefaults() = runTest {
        var capturedHistory: List<ConversationTurn> = emptyList()
        var capturedQuery = ""

        val recordingLlm = object : LocalLlmRuntime {
            override fun currentBackendMode(): InferenceBackendMode =
                InferenceBackendMode.MEDIAPIPE_ON_DEVICE_LLM

            override fun streamResponse(
                queryUk: String,
                ragContext: List<RagProtocolDocument>,
                profile: MedicalProfileEntity?,
                clinicalState: CasualtyClinicalState,
                conversationHistory: List<ConversationTurn>
            ): Flow<String> = flow {
                capturedQuery = queryUk
                capturedHistory = conversationHistory
                emit("Для болю в коліні інтенсивністю $queryUk забезпечте спокій і холод на 15 хвилин.")
            }
        }

        val dispatcher = HybridTriageDispatcher(
            tier1Matcher = Tier1ReflexMatcher(),
            tier2Classifier = Tier2VectorClassifier(documents),
            tier3LlmRuntime = recordingLlm,
            marchStateMachine = fsm,
            safetyGatekeeper = gatekeeper
        )

        val priorTurns = listOf(
            ConversationTurn(isUser = true, textUk = "У мене болить ліве коліно після бігу"),
            ConversationTurn(isUser = false, textUk = "Оцініть інтенсивність болю в коліні.")
        )

        val updates = dispatcher.dispatch(
            queryUk = "5 / 10",
            currentClinicalState = CasualtyClinicalState(),
            medicalProfile = null,
            conversationHistory = priorTurns,
            forceLlmContextFollowUp = true
        ).toList()

        val finalUpdate = updates.last()
        assertEquals(DispatchTier.TIER_3_LLM, finalUpdate.tier)
        assertEquals("5 / 10", capturedQuery)
        assertEquals(2, capturedHistory.size)
        assertEquals("У мене болить ліве коліно після бігу", capturedHistory.first().textUk)
        assertFalse(finalUpdate.safeTextUk.contains("головний біль", ignoreCase = true))
        assertNull("No widget should render when LLM omits [WIDGET_*] tags", finalUpdate.clarifyingWidget)
    }

    @Test
    fun llmDrivenClarifyingWidget_isParsedAndRenderedDynamicallyForAnySymptom() = runTest {
        val dynamicLlm = object : LocalLlmRuntime {
            override fun currentBackendMode(): InferenceBackendMode =
                InferenceBackendMode.MEDIAPIPE_ON_DEVICE_LLM

            override fun streamResponse(
                queryUk: String,
                ragContext: List<RagProtocolDocument>,
                profile: MedicalProfileEntity?,
                clinicalState: CasualtyClinicalState,
                conversationHistory: List<ConversationTurn>
            ): Flow<String> = flow {
                emit("1. Утримайтесь від твердої їжі.\n")
                emit("2. Пийте воду дрібними ковтками.\n")
                emit("[WIDGET_TITLE]: Що ще турбує?\n")
                emit("[WIDGET_OPTIONS]: Гарячка | Запаморочення | Біль у животі")
            }
        }

        val dispatcher = HybridTriageDispatcher(
            tier1Matcher = Tier1ReflexMatcher(),
            tier2Classifier = Tier2VectorClassifier(documents),
            tier3LlmRuntime = dynamicLlm,
            marchStateMachine = fsm,
            safetyGatekeeper = gatekeeper
        )

        val updates = dispatcher.dispatch(
            queryUk = "у мене блювота",
            currentClinicalState = CasualtyClinicalState(),
            medicalProfile = null
        ).toList()

        val finalUpdate = updates.last()
        assertEquals(DispatchTier.TIER_3_LLM, finalUpdate.tier)
        assertFalse(finalUpdate.isTraumaContext)
        assertFalse(finalUpdate.safeTextUk.contains("[WIDGET_"))
        val widget = finalUpdate.clarifyingWidget as? ClarifyingWidgetSpec.ChoiceQuiz
        assertNotNull(widget)
        assertEquals("Що ще турбує?", widget!!.promptUk)
        assertEquals(listOf("Гарячка", "Запаморочення", "Біль у животі"), widget.optionsUk)
    }

    @Test
    fun otherPersonMode_isolatesPersonalProfileAndDoesNotAttachHardcodedWidgetsInFallback() = runTest {
        val fallbackLlm = object : LocalLlmRuntime {
            override fun currentBackendMode(): InferenceBackendMode =
                InferenceBackendMode.GROUNDED_LOCAL_RAG_FALLBACK

            override fun streamResponse(
                queryUk: String,
                ragContext: List<RagProtocolDocument>,
                profile: MedicalProfileEntity?,
                clinicalState: CasualtyClinicalState,
                conversationHistory: List<ConversationTurn>
            ): Flow<String> = flow {
                emit("Опишіть симптоми детальніше.")
            }
        }

        val dispatcher = HybridTriageDispatcher(
            tier1Matcher = Tier1ReflexMatcher(),
            tier2Classifier = Tier2VectorClassifier(documents),
            tier3LlmRuntime = fallbackLlm,
            marchStateMachine = fsm,
            safetyGatekeeper = gatekeeper
        )

        val updates = dispatcher.dispatch(
            queryUk = "у мене блювота",
            currentClinicalState = CasualtyClinicalState(
                patientAllergies = listOf("Пеніцилін"),
                patientDiagnoses = listOf("Цукровий діабет 1 типу")
            ),
            medicalProfile = null // "Інша особа"
        ).toList()

        val result = updates.last()
        assertFalse(result.isTraumaContext)
        assertTrue(result.updatedClinicalState.patientAllergies.isEmpty())
        assertTrue(result.updatedClinicalState.patientDiagnoses.isEmpty())
        assertNull("Fallback must NOT attach hardcoded clarifying widgets", result.clarifyingWidget)
    }

    @Test
    fun conciseMedicationGatekeeperGuidance_andMarchNonDeadClicksWorkCleanly() {
        val bleedingConscious = CasualtyClinicalState(
            hasMassiveHemorrhage = true,
            isConscious = true,
            hasPenetratingTorsoTrauma = false
        )
        val guidance = gatekeeper.buildConciseGuidanceUk(bleedingConscious)
        assertTrue(guidance.contains("НПЗЗ"))
        assertTrue(guidance.contains("Парацетамол"))

        val obstructedAirway = CasualtyClinicalState(
            currentStage = MarchStage.AIRWAY,
            isConscious = false,
            isAirwayPatent = false
        )
        val afterNo = fsm.reduce(obstructedAirway, MarchEvent.AnswerBinary(answerYes = false))
        assertEquals(1, afterNo.escalationCount)
        assertNotNull(afterNo.activeFeedbackUk)
    }
}
