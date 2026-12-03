package com.tacmed.ai.domain.ai

import com.tacmed.ai.data.local.entity.MedicalProfileEntity
import com.tacmed.ai.domain.safety.CasualtyClinicalState
import com.tacmed.ai.domain.safety.MarchEvent
import com.tacmed.ai.domain.safety.MarchStage
import com.tacmed.ai.domain.safety.MarchStateMachine
import com.tacmed.ai.domain.safety.MedicationSafetyGatekeeper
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
    fun clarificationFlow_buildsChoiceAndSliderWidgetsAndMatchesBranchesCleanly() {
        val feverDoc = documents.first { it.id == "urgent_high_fever" }
        val sliderWidget = feverDoc.clarificationFlow!!.toWidgetSpec(feverDoc.id) as? ClarifyingWidgetSpec.ScaleSlider
        assertNotNull("Expected ScaleSlider for high fever protocol", sliderWidget)
        assertEquals(36.5f, sliderWidget!!.minValue, 0.01f)
        assertEquals(41.0f, sliderWidget.maxValue, 0.01f)
        assertEquals("°C", sliderWidget.unitUk)

        val matchedHigh = feverDoc.clarificationFlow!!.matchBranch("39.8 °C")
        assertNotNull(matchedHigh)
        assertTrue(matchedHigh!!.second.urgencyWarningUk?.contains("103") == true)

        val allergyDoc = documents.first { it.id == "urgent_allergic_reaction_anaphylaxis" }
        val choiceWidget = allergyDoc.clarificationFlow!!.toWidgetSpec(allergyDoc.id) as? ClarifyingWidgetSpec.ChoiceQuiz
        assertNotNull("Expected ChoiceQuiz for allergy/anaphylaxis protocol", choiceWidget)
        assertEquals(2, choiceWidget!!.optionsUk.size)

        val matchedAnaphylaxis = allergyDoc.clarificationFlow!!.matchBranch("Так, є набряк обличчя/горла або задишка")
        assertNotNull(matchedAnaphylaxis)
        assertTrue(matchedAnaphylaxis!!.second.stepsUk.any { it.contains("ЕпіПен") })
    }

    @Test
    fun otherPersonMode_isolatesPersonalProfileWhileMyProfileIncludesAllergyNotes() = runTest {
        val runtime = object : SemanticSearchRuntime {
            override fun currentBackendMode(): InferenceBackendMode = InferenceBackendMode.ONNX_SEMANTIC_NEURAL
            override fun isReady(): Boolean = true
            override suspend fun search(queryUk: String, topK: Int): SemanticMatchResult = SemanticMatchResult(
                bestProtocolId = "urgent_vomiting_nausea_poisoning",
                bestMedicalScore = 0.88f,
                bestNonMedicalAnchorId = "ood_greetings",
                bestNonMedicalScore = 0.72f,
                isOutOfDomain = false,
                rankedProtocolScores = listOf("urgent_vomiting_nausea_poisoning" to 0.88f),
                latencyMs = 6.0,
                backendMode = InferenceBackendMode.ONNX_SEMANTIC_NEURAL
            )
        }

        val dispatcher = HybridTriageDispatcher(
            tier1Matcher = Tier1ReflexMatcher(),
            tier2Classifier = Tier2VectorClassifier(documents),
            semanticRuntime = runtime,
            documents = documents,
            marchStateMachine = fsm,
            safetyGatekeeper = gatekeeper
        )

        // 1. "Інша особа" -> medicalProfile is null -> personal allergies MUST NOT leak
        val otherPersonResult = dispatcher.dispatch(
            queryUk = "у людини блювота і нудота",
            currentClinicalState = CasualtyClinicalState(
                patientAllergies = listOf("Пеніцилін"),
                patientDiagnoses = listOf("Цукровий діабет 1 типу")
            ),
            medicalProfile = null
        ).toList().last()

        assertFalse(otherPersonResult.isTraumaContext)
        assertTrue(otherPersonResult.updatedClinicalState.patientAllergies.isEmpty())
        assertTrue(otherPersonResult.updatedClinicalState.patientDiagnoses.isEmpty())
        assertFalse(otherPersonResult.safeTextUk.contains("Пеніцилін"))

        // 2. "Мій профіль" -> personal allergies & diagnoses ARE applied
        dispatcher.resetActiveProtocol()
        val myProfileResult = dispatcher.dispatch(
            queryUk = "у мене блювота і нудота",
            currentClinicalState = CasualtyClinicalState(),
            medicalProfile = mockProfile
        ).toList().last()

        assertTrue(myProfileResult.updatedClinicalState.patientAllergies.isNotEmpty())
        assertTrue(myProfileResult.safeTextUk.contains("Врахуйте дані вашого профілю"))
    }

    @Test
    fun widgetTagParser_remainsBackwardCompatibleWithChoiceAndSliderTags() {
        val raw = """
            Ось перші кроки.
            [WIDGET_SLIDER]: Температура тіла | 36.0 | 41.0 | °C
        """.trimIndent()

        val parsed = LlmWidgetTagParser.parse(raw)
        assertEquals("Ось перші кроки.", parsed.cleanTextUk)
        val slider = parsed.widget as? ClarifyingWidgetSpec.ScaleSlider
        assertNotNull(slider)
        assertEquals("°C", slider!!.unitUk)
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
