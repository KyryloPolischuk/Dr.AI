package com.tacmed.ai.domain.ai

import com.tacmed.ai.data.local.entity.MedicalProfileEntity
import com.tacmed.ai.domain.safety.CasualtyClinicalState
import com.tacmed.ai.domain.safety.ClinicalTrigger
import com.tacmed.ai.domain.safety.MarchStage
import com.tacmed.ai.domain.safety.MarchStateMachine
import com.tacmed.ai.domain.safety.MedicationSafetyGatekeeper
import com.tacmed.ai.domain.safety.RecommendedWidget
import com.tacmed.ai.notifications.ReminderScheduler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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
            tier3LlmRuntime = FakeStreamingLlmRuntime(listOf("Не повинно викликатися")),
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
        assertTrue(result.isStreamingComplete)
    }

    @Test
    fun tier2Dispatch_resolvesVectorProtocolMatchWithoutInvokingLlm() = runTest {
        val dispatcher = HybridTriageDispatcher(
            tier1Matcher = tier1,
            tier2Classifier = tier2,
            tier3LlmRuntime = FakeStreamingLlmRuntime(listOf("Не повинно викликатися")),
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
        assertTrue(result.matchedProtocolTitleUk?.contains("опіки", ignoreCase = true) == true)
        assertTrue((result.confidenceScore ?: 0.0) >= Tier2VectorClassifier.DEFAULT_MATCH_THRESHOLD)
        assertTrue(result.isStreamingComplete)
    }

    @Test
    fun tier3Dispatch_streamsTokensAndSafetyGatekeeperOverridesUnsafeNsaidHallucination() = runTest {
        // Simulate an on-device LLM erroneously recommending Ibuprofen and Aspirin during hemorrhage
        val rogueLlm = FakeStreamingLlmRuntime(
            tokens = listOf(
                "Спробуйте дати пораненому ",
                "Ібупрофен 400 мг ",
                "та Аспірин ",
                "для зменшення болю."
            )
        )
        val dispatcher = HybridTriageDispatcher(
            tier1Matcher = tier1,
            tier2Classifier = tier2,
            tier3LlmRuntime = rogueLlm,
            marchStateMachine = fsm,
            safetyGatekeeper = gatekeeper
        )

        val bleedingState = CasualtyClinicalState(
            hasMassiveHemorrhage = true,
            isConscious = true,
            hasPenetratingTorsoTrauma = false
        )

        val updates = dispatcher.dispatch(
            queryUk = "незвична ломота в суглобах та легка втома після сну",
            currentClinicalState = bleedingState,
            medicalProfile = mockProfile
        ).toList()

        assertTrue(updates.size >= 2)
        val finalUpdate = updates.last()
        assertEquals(DispatchTier.TIER_3_LLM, finalUpdate.tier)
        assertTrue(finalUpdate.isStreamingComplete)
        assertTrue("Gatekeeper MUST override unsafe LLM NSAID recommendation", finalUpdate.wasSafetyOverridden)
        assertTrue(finalUpdate.safeTextUk.contains("БЛОКУВАННЯ БЕЗПЕКИ"))
        assertTrue(finalUpdate.detectedUnsafeTerms.any { it.contains("Ібупрофен", ignoreCase = true) })
        assertTrue(finalUpdate.detectedUnsafeTerms.any { it.contains("Аспірин", ignoreCase = true) })
        assertTrue(finalUpdate.updatedClinicalState.blockedMedicationsLog.isNotEmpty())
    }

    @Test
    fun reminderScheduler_computesNextTriggerSameDayAndNextDayRolloverCorrectly() {
        val zone = ZoneId.of("Europe/Kyiv")
        val now = ZonedDateTime.of(2026, 11, 30, 10, 0, 0, 0, zone)

        // 13:00 is later today -> should schedule for 2026-11-30 13:00 (3 hours later)
        val todayTriggerMs = ReminderScheduler.computeNextTriggerEpochMs(hour = 13, minute = 0, now = now)
        val expectedTodayMs = now.plusHours(3).toInstant().toEpochMilli()
        assertEquals(expectedTodayMs, todayTriggerMs)

        // 08:00 already passed today -> should roll over to 2026-12-01 08:00 (22 hours later)
        val tomorrowTriggerMs = ReminderScheduler.computeNextTriggerEpochMs(hour = 8, minute = 0, now = now)
        val expectedTomorrowMs = now.plusHours(22).toInstant().toEpochMilli()
        assertEquals(expectedTomorrowMs, tomorrowTriggerMs)

        // forceNextDay = true for 13:00 -> should schedule for tomorrow 13:00 (27 hours later)
        val forcedNextDayMs = ReminderScheduler.computeNextTriggerEpochMs(
            hour = 13,
            minute = 0,
            now = now,
            forceNextDay = true
        )
        assertEquals(now.plusHours(27).toInstant().toEpochMilli(), forcedNextDayMs)
    }

    private class FakeStreamingLlmRuntime(
        private val tokens: List<String>
    ) : LocalLlmRuntime {
        override fun currentBackendMode(): InferenceBackendMode =
            InferenceBackendMode.MEDIAPIPE_ON_DEVICE_LLM

        override fun streamResponse(
            queryUk: String,
            ragContext: List<RagProtocolDocument>,
            profile: MedicalProfileEntity?,
            clinicalState: CasualtyClinicalState,
            conversationHistory: List<ConversationTurn>
        ): Flow<String> = flow {
            tokens.forEach { emit(it) }
        }
    }
}
