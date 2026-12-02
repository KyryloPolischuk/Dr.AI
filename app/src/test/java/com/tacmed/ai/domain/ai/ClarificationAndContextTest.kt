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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class ClarificationAndContextTest {

    private lateinit var documents: List<RagProtocolDocument>
    private lateinit var dispatcher: HybridTriageDispatcher
    private lateinit var clarificationEngine: ClarificationEngine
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
        clarificationEngine = ClarificationEngine()
        mockProfile = MedicalProfileEntity.defaultMockProfile(nowMs = 1_750_000_000_000L)

        dispatcher = HybridTriageDispatcher(
            tier1Matcher = Tier1ReflexMatcher(),
            tier2Classifier = Tier2VectorClassifier(documents),
            tier3LlmRuntime = object : LocalLlmRuntime {
                override fun currentBackendMode(): InferenceBackendMode =
                    InferenceBackendMode.GROUNDED_LOCAL_RAG_FALLBACK

                override fun streamResponse(
                    queryUk: String,
                    ragContext: List<RagProtocolDocument>,
                    profile: MedicalProfileEntity?,
                    clinicalState: CasualtyClinicalState
                ): Flow<String> = flow {
                    emit("Уточніть характер симптомів, щоб підібрати точний план дій.")
                }
            },
            marchStateMachine = fsm,
            safetyGatekeeper = gatekeeper,
            clarificationEngine = clarificationEngine
        )
    }

    @Test
    fun vomitingQuery_inOtherPersonMode_neverTriggersMarchAndNeverLeaksPersonalProfile() = runTest {
        val updates = dispatcher.dispatch(
            queryUk = "у мене блювота",
            currentClinicalState = CasualtyClinicalState(
                patientAllergies = listOf("Пеніцилін"),
                patientDiagnoses = listOf("Цукровий діабет 1 типу")
            ),
            medicalProfile = null // "Інша особа" mode
        ).toList()

        val result = updates.single()
        assertEquals(DispatchTier.TIER_2_VECTOR, result.tier)
        assertEquals("urgent_vomiting_nausea_poisoning", result.matchedProtocolId)
        assertFalse("Vomiting must NOT trigger combat trauma M.A.R.C.H. context", result.isTraumaContext)
        assertFalse(result.safeTextUk.contains("діабет", ignoreCase = true))
        assertFalse(result.safeTextUk.contains("Пеніцилін", ignoreCase = true))
        assertTrue(result.updatedClinicalState.patientAllergies.isEmpty())
        assertTrue(result.updatedClinicalState.patientDiagnoses.isEmpty())

        // Must attach ChoiceQuiz clarifying widget with custom input enabled
        val widget = result.clarifyingWidget as? ClarifyingWidgetSpec.ChoiceQuiz
        assertNotNull("Expected interactive ChoiceQuiz for vomiting", widget)
        assertTrue(widget!!.allowCustomInput)
        assertTrue(widget.optionsUk.any { it.contains("отруєння", ignoreCase = true) })
        assertTrue(widget.optionsUk.any { it.contains("температура", ignoreCase = true) })
    }

    @Test
    fun vomitingQuery_inMyProfileMode_injectsClinicallyRelevantDiabetesGuidance() = runTest {
        val updates = dispatcher.dispatch(
            queryUk = "у мене блювота",
            currentClinicalState = CasualtyClinicalState(),
            medicalProfile = mockProfile // "Мій профіль" mode
        ).toList()

        val result = updates.single()
        assertTrue(result.safeTextUk.contains("діабет", ignoreCase = true))
        assertTrue(result.updatedClinicalState.patientDiagnoses.any { it.contains("діабет", ignoreCase = true) })
    }

    @Test
    fun vomitingClarification_selectingHighFever_chainsIntoTemperatureSliderAndResolvesFeverPlan() {
        val step1 = clarificationEngine.resolveSelection(
            contextId = ClarificationEngine.CTX_VOMITING,
            selectionUk = "Є висока температура",
            profile = null
        )
        val slider = step1.followUpWidget as? ClarifyingWidgetSpec.ScaleSlider
        assertNotNull("Expected follow-up temperature slider", slider)
        assertEquals(36.0f, slider!!.minValue, 0.01f)
        assertEquals(41.0f, slider.maxValue, 0.01f)
        assertEquals("°C", slider.unitUk)

        val step2 = clarificationEngine.resolveSelection(
            contextId = ClarificationEngine.CTX_FEVER_TEMP,
            selectionUk = "39.8 °C",
            numericValue = 39.8f,
            profile = null
        )
        assertTrue(step2.responseUk.contains("39.8 °C"))
        assertTrue(step2.responseUk.contains("103"))
        assertTrue(step2.showMedicationSafety)
    }

    @Test
    fun conciseMedicationGatekeeperGuidance_returnsSingleTailoredSentence() {
        val bleedingConscious = CasualtyClinicalState(
            hasMassiveHemorrhage = true,
            isConscious = true,
            hasPenetratingTorsoTrauma = false
        )
        val guidance = gatekeeper.buildConciseGuidanceUk(bleedingConscious)
        assertTrue(guidance.contains("НПЗЗ"))
        assertTrue(guidance.contains("Парацетамол"))

        val unconscious = CasualtyClinicalState(
            hasMassiveHemorrhage = false,
            isConscious = false,
            hasPenetratingTorsoTrauma = false
        )
        val unconsciousGuidance = gatekeeper.buildConciseGuidanceUk(unconscious)
        assertTrue(unconsciousGuidance.contains("непритомна", ignoreCase = true))
    }

    @Test
    fun marchSecondaryButtons_neverProduceDeadClicksAndAlwaysEmitActionableFeedback() {
        val obstructedAirway = CasualtyClinicalState(
            currentStage = MarchStage.AIRWAY,
            isConscious = false,
            isAirwayPatent = false
        )
        val afterNo = fsm.reduce(obstructedAirway, MarchEvent.AnswerBinary(answerYes = false))
        assertEquals(1, afterNo.escalationCount)
        assertNotNull(afterNo.activeFeedbackUk)
        assertTrue(afterNo.activeFeedbackUk!!.contains("Обструкція"))

        val painStage = CasualtyClinicalState(
            currentStage = MarchStage.PAIN_AND_MEDICATION,
            painScore = 6
        )
        val stayPain = fsm.reduce(painStage, MarchEvent.AnswerBinary(answerYes = false))
        assertEquals(1, stayPain.escalationCount)
        assertNotNull(stayPain.activeFeedbackUk)
        assertTrue(stayPain.activeFeedbackUk!!.contains("6/10"))

        val evacStage = CasualtyClinicalState(currentStage = MarchStage.EVACUATION_CARD)
        val stayEvac = fsm.reduce(evacStage, MarchEvent.AnswerBinary(answerYes = false))
        assertEquals(1, stayEvac.escalationCount)
        assertNotNull(stayEvac.activeFeedbackUk)
    }
}
