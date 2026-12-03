package com.tacmed.ai.domain.ai

import com.tacmed.ai.data.local.entity.MedicalProfileEntity
import com.tacmed.ai.domain.safety.CasualtyClinicalState
import com.tacmed.ai.domain.safety.ClinicalTrigger
import com.tacmed.ai.domain.safety.MarchStage
import com.tacmed.ai.domain.safety.MarchStateMachine
import com.tacmed.ai.domain.safety.MedicationSafetyGatekeeper
import com.tacmed.ai.domain.safety.RecommendedWidget
import com.tacmed.ai.notifications.ReminderScheduler
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime

class HybridTriageDispatcherTest {

    private lateinit var documents: List<RagProtocolDocument>
    private lateinit var tier1: Tier1ReflexMatcher
    private lateinit var tier2: Tier2VectorClassifier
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
        tier1 = Tier1ReflexMatcher()
        tier2 = Tier2VectorClassifier(documents)
        fsm = MarchStateMachine()
        gatekeeper = MedicationSafetyGatekeeper()
        mockProfile = MedicalProfileEntity.defaultMockProfile(nowMs = 1_750_000_000_000L)
    }

    @Test
    fun tier1Dispatch_interceptsCriticalHemorrhageInUnder20MsAndUpdatesFsm() = runTest {
        val dispatcher = HybridTriageDispatcher(
            tier1Matcher = tier1,
            tier2Classifier = tier2,
            semanticRuntime = FallbackSemanticRuntime(),
            documents = documents,
            marchStateMachine = fsm,
            safetyGatekeeper = gatekeeper
        )

        val updates = dispatcher.dispatch(
            queryUk = "У пораненого масивна кровотеча на лівій нозі!",
            currentClinicalState = CasualtyClinicalState(),
            medicalProfile = mockProfile
        ).toList()

        assertEquals(1, updates.size)
        val result = updates.single()
        assertEquals(DispatchTier.TIER_1_REFLEX, result.tier)
        assertTrue(result.latencyMs < 20.0)
        assertEquals(ClinicalTrigger.MASSIVE_HEMORRHAGE, result.triggeredClinicalEvent)
        assertEquals(RecommendedWidget.TOURNIQUET_TIMER, result.recommendedWidget)
        assertEquals(MarchStage.MASSIVE_HEMORRHAGE, result.updatedClinicalState.currentStage)
        assertEquals(true, result.updatedClinicalState.hasMassiveHemorrhage)
        assertFalse(result.isOutOfDomain)
        assertTrue(result.isStreamingComplete)
    }

    @Test
    fun tfidfFallback_resolvesConfidentProtocolMatchWhenOnnxModelNotInstalled() = runTest {
        val dispatcher = HybridTriageDispatcher(
            tier1Matcher = tier1,
            tier2Classifier = tier2,
            semanticRuntime = FallbackSemanticRuntime(),
            documents = documents,
            marchStateMachine = fsm,
            safetyGatekeeper = gatekeeper
        )

        val updates = dispatcher.dispatch(
            queryUk = "термічний опік руки, на шкірі є пухирі",
            currentClinicalState = CasualtyClinicalState(
                hasMassiveHemorrhage = false,
                isConscious = true,
                hasPenetratingTorsoTrauma = false
            ),
            medicalProfile = mockProfile
        ).toList()

        assertEquals(1, updates.size)
        val result = updates.single()
        assertEquals(DispatchTier.TIER_2_VECTOR, result.tier)
        assertEquals(InferenceBackendMode.TFIDF_FALLBACK, result.backendMode)
        assertEquals("tccc_burns_management", result.matchedProtocolId)
        assertTrue(result.matchedProtocolTitleUk?.contains("опіки", ignoreCase = true) == true)
        assertTrue((result.confidenceScore ?: 0.0) >= Tier2VectorClassifier.DEFAULT_MATCH_THRESHOLD)
        assertFalse(result.isOutOfDomain)
        assertTrue(result.isStreamingComplete)
    }

    @Test
    fun semanticMatch_safetyGatekeeperOverridesUnsafeNsaidDuringBleeding() = runTest {
        // Inject a synthetic protocol whose text suggests unsafe NSAIDs during active hemorrhage
        val unsafeDoc = RagProtocolDocument(
            id = "test_unsafe_analgesia_doc",
            category = "COMBAT_TRAUMA",
            marchStage = "PAIN_AND_MEDICATION",
            titleUk = "Знеболення при пораненні",
            keywordsUk = listOf("знеболення"),
            summaryUk = "Дайте пораненому Ібупрофен 400 мг та Аспірин для зменшення болю.",
            stepsUk = listOf("1. Дайте Ібупрофен."),
            contraindicationsUk = ""
        )
        val allDocs = documents + unsafeDoc
        val fixedRuntime = FakeSemanticRuntime(
            result = SemanticMatchResult(
                bestProtocolId = "test_unsafe_analgesia_doc",
                bestMedicalScore = 0.91f,
                bestNonMedicalAnchorId = "ood_greetings",
                bestNonMedicalScore = 0.72f,
                isOutOfDomain = false,
                rankedProtocolScores = listOf("test_unsafe_analgesia_doc" to 0.91f),
                latencyMs = 8.4,
                backendMode = InferenceBackendMode.ONNX_SEMANTIC_NEURAL
            )
        )
        val dispatcher = HybridTriageDispatcher(
            tier1Matcher = tier1,
            tier2Classifier = Tier2VectorClassifier(allDocs),
            semanticRuntime = fixedRuntime,
            documents = allDocs,
            marchStateMachine = fsm,
            safetyGatekeeper = gatekeeper
        )

        val bleedingState = CasualtyClinicalState(
            hasMassiveHemorrhage = true,
            isConscious = true,
            hasPenetratingTorsoTrauma = false
        )

        val updates = dispatcher.dispatch(
            queryUk = "поранення з сильним болем, які ліки дати?",
            currentClinicalState = bleedingState,
            medicalProfile = mockProfile
        ).toList()

        val finalUpdate = updates.last()
        assertEquals(DispatchTier.TIER_3_SEMANTIC, finalUpdate.tier)
        assertTrue(finalUpdate.isStreamingComplete)
        assertTrue("Gatekeeper MUST override unsafe NSAID recommendation", finalUpdate.wasSafetyOverridden)
        assertTrue(finalUpdate.safeTextUk.contains("БЛОКУВАННЯ БЕЗПЕКИ"))
        assertTrue(finalUpdate.detectedUnsafeTerms.any { it.contains("Ібупрофен", ignoreCase = true) })
        assertTrue(finalUpdate.detectedUnsafeTerms.any { it.contains("Аспірин", ignoreCase = true) })
        assertTrue(finalUpdate.updatedClinicalState.blockedMedicationsLog.isNotEmpty())
    }

    @Test
    fun reminderScheduler_computesNextTriggerSameDayAndNextDayRolloverCorrectly() {
        val zone = ZoneId.of("Europe/Kyiv")
        val now = ZonedDateTime.of(2026, 11, 30, 10, 0, 0, 0, zone)

        val todayTriggerMs = ReminderScheduler.computeNextTriggerEpochMs(hour = 13, minute = 0, now = now)
        val expectedTodayMs = now.plusHours(3).toInstant().toEpochMilli()
        assertEquals(expectedTodayMs, todayTriggerMs)

        val tomorrowTriggerMs = ReminderScheduler.computeNextTriggerEpochMs(hour = 8, minute = 0, now = now)
        val expectedTomorrowMs = now.plusHours(22).toInstant().toEpochMilli()
        assertEquals(expectedTomorrowMs, tomorrowTriggerMs)

        val forcedNextDayMs = ReminderScheduler.computeNextTriggerEpochMs(
            hour = 13,
            minute = 0,
            now = now,
            forceNextDay = true
        )
        assertEquals(now.plusHours(27).toInstant().toEpochMilli(), forcedNextDayMs)
    }

    private class FallbackSemanticRuntime : SemanticSearchRuntime {
        override fun currentBackendMode(): InferenceBackendMode = InferenceBackendMode.TFIDF_FALLBACK
        override fun isReady(): Boolean = false
        override suspend fun search(queryUk: String, topK: Int): SemanticMatchResult? = null
    }

    private class FakeSemanticRuntime(
        private val result: SemanticMatchResult?
    ) : SemanticSearchRuntime {
        override fun currentBackendMode(): InferenceBackendMode = InferenceBackendMode.ONNX_SEMANTIC_NEURAL
        override fun isReady(): Boolean = result != null
        override suspend fun search(queryUk: String, topK: Int): SemanticMatchResult? = result
    }
}
