package com.tacmed.ai.domain.safety

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MarchStateMachineTest {

    private lateinit var fsm: MarchStateMachine

    @Before
    fun setUp() {
        fsm = MarchStateMachine()
    }

    @Test
    fun initialState_startsAtMassiveHemorrhage() {
        val state = CasualtyClinicalState()
        val prompt = fsm.describeCurrentStage(state)

        assertEquals(MarchStage.MASSIVE_HEMORRHAGE, state.currentStage)
        assertEquals(MarchStage.MASSIVE_HEMORRHAGE, prompt.stage)
        assertEquals(RecommendedWidget.TOURNIQUET_TIMER, prompt.recommendedWidget)
        assertFalse(prompt.isCriticalAlert)
    }

    @Test
    fun massiveHemorrhageYes_activatesCriticalTourniquetAlertAndBlocksForwardNavigation() {
        val initial = CasualtyClinicalState()
        val bleedingState = fsm.reduce(initial, MarchEvent.AnswerBinary(answerYes = true))
        val prompt = fsm.describeCurrentStage(bleedingState)

        assertEquals(MarchStage.MASSIVE_HEMORRHAGE, bleedingState.currentStage)
        assertEquals(true, bleedingState.hasMassiveHemorrhage)
        assertFalse(bleedingState.isBleedingControlled)
        assertTrue(prompt.isCriticalAlert)
        assertFalse(prompt.canProceedToNextStage)
        assertNotNull(prompt.blockingReasonUk)
        assertEquals(RecommendedWidget.TOURNIQUET_TIMER, prompt.recommendedWidget)

        // Attempt to skip forward without forceOverride must be blocked
        val blockedAttempt = fsm.reduce(
            bleedingState,
            MarchEvent.NavigateToStage(MarchStage.AIRWAY, forceOverride = false)
        )
        assertEquals(MarchStage.MASSIVE_HEMORRHAGE, blockedAttempt.currentStage)

        // Explicit medic forceOverride is allowed and logged
        val forced = fsm.reduce(
            bleedingState,
            MarchEvent.NavigateToStage(MarchStage.AIRWAY, forceOverride = true)
        )
        assertEquals(MarchStage.AIRWAY, forced.currentStage)
        assertTrue(forced.interventionsLog.any { it.contains("Ручний перехід") })
    }

    @Test
    fun markBleedingControlledWithTourniquet_recordsTimestampAndAdvancesToAirway() {
        val bleeding = fsm.reduce(CasualtyClinicalState(), MarchEvent.AnswerBinary(true))
        val fixedTimestamp = 1_700_000_000_000L

        val controlled = fsm.reduce(
            bleeding,
            MarchEvent.MarkBleedingControlled(
                tourniquetUsed = true,
                location = "Права нога",
                timestampMs = fixedTimestamp
            )
        )

        assertTrue(controlled.isBleedingControlled)
        assertTrue(controlled.tourniquetApplied)
        assertEquals("Права нога", controlled.tourniquetLocation)
        assertEquals(fixedTimestamp, controlled.tourniquetAppliedAtEpochMs)
        assertEquals(MarchStage.AIRWAY, controlled.currentStage)
        assertTrue(MarchStage.MASSIVE_HEMORRHAGE in controlled.completedStages)
    }

    @Test
    fun airwayObstructed_blocksUntilSecured() {
        val airwayStage = fsm.reduce(CasualtyClinicalState(), MarchEvent.AnswerBinary(false))
        assertEquals(MarchStage.AIRWAY, airwayStage.currentStage)

        val obstructed = fsm.reduce(airwayStage, MarchEvent.AnswerBinary(false))
        assertEquals(false, obstructed.isConscious)
        assertEquals(false, obstructed.isAirwayPatent)
        assertEquals(MarchStage.AIRWAY, obstructed.currentStage)
        assertTrue(fsm.describeCurrentStage(obstructed).isCriticalAlert)

        // Forward skip blocked while airway is not patent
        val skipped = fsm.reduce(obstructed, MarchEvent.NavigateToStage(MarchStage.RESPIRATION))
        assertEquals(MarchStage.AIRWAY, skipped.currentStage)

        // Securing airway advances to RESPIRATION while keeping isConscious == false
        val secured = fsm.reduce(obstructed, MarchEvent.MarkAirwaySecured)
        assertEquals(true, secured.isAirwayPatent)
        assertEquals(false, secured.isConscious)
        assertEquals(MarchStage.RESPIRATION, secured.currentStage)
    }

    @Test
    fun respirationNoBreathing_activatesCprMetronomeAndTracksCycles() {
        var state = CasualtyClinicalState()
        state = fsm.reduce(state, MarchEvent.AnswerBinary(false)) // M -> No bleeding -> A
        state = fsm.reduce(state, MarchEvent.AnswerBinary(true))  // A -> Conscious -> R

        val noBreathing = fsm.reduce(state, MarchEvent.AnswerBinary(false))
        val prompt = fsm.describeCurrentStage(noBreathing)

        assertEquals(MarchStage.RESPIRATION, noBreathing.currentStage)
        assertEquals(false, noBreathing.isBreathing)
        assertEquals(false, noBreathing.hasPulse)
        assertEquals(false, noBreathing.isConscious)
        assertTrue(prompt.isCriticalAlert)
        assertEquals(RecommendedWidget.CPR_METRONOME, prompt.recommendedWidget)

        val withCycles = fsm.reduce(noBreathing, MarchEvent.RecordCprCycles(3))
        assertEquals(3, withCycles.cprCyclesCompleted)

        // Breathing restored -> next sub-question asks about penetrating torso trauma
        val revived = fsm.reduce(withCycles, MarchEvent.AnswerBinary(true))
        assertEquals(true, revived.isBreathing)
        assertEquals(MarchStage.RESPIRATION, revived.currentStage)
        assertNull(revived.hasPenetratingTorsoTrauma)
    }

    @Test
    fun penetratingTorsoTrauma_requiresChestSealAndSetsFlagForGatekeeper() {
        var state = CasualtyClinicalState()
        state = fsm.reduce(state, MarchEvent.AnswerBinary(false)) // M -> A
        state = fsm.reduce(state, MarchEvent.AnswerBinary(true))  // A -> R
        state = fsm.reduce(state, MarchEvent.AnswerBinary(true))  // R: breathing = true
        state = fsm.reduce(state, MarchEvent.AnswerBinary(true))  // R: penetrating torso trauma = true

        assertEquals(true, state.hasPenetratingTorsoTrauma)
        assertFalse(state.chestSealApplied)
        assertEquals(MarchStage.RESPIRATION, state.currentStage)
        assertTrue(fsm.describeCurrentStage(state).isCriticalAlert)

        val sealed = fsm.reduce(state, MarchEvent.MarkChestSealApplied)
        assertTrue(sealed.chestSealApplied)
        assertEquals(true, sealed.hasPenetratingTorsoTrauma)
        assertEquals(MarchStage.CIRCULATION, sealed.currentStage)
    }

    @Test
    fun fullMarchHappyPath_generatesCompleteDdForm1380Entity() {
        var state = CasualtyClinicalState()
        state = fsm.reduce(state, MarchEvent.AnswerBinary(true)) // M: massive hemorrhage
        state = fsm.reduce(
            state,
            MarchEvent.MarkBleedingControlled(
                tourniquetUsed = true,
                location = "Ліва рука",
                timestampMs = 1_750_000_000_000L
            )
        )
        state = fsm.reduce(state, MarchEvent.AnswerBinary(true))  // A: conscious & patent -> R
        state = fsm.reduce(state, MarchEvent.AnswerBinary(true))  // R: breathing = true
        state = fsm.reduce(state, MarchEvent.AnswerBinary(false)) // R: penetrating torso = false -> C
        state = fsm.reduce(state, MarchEvent.AnswerBinary(false)) // C: shock = false -> H
        state = fsm.reduce(state, MarchEvent.AnswerBinary(true))  // H: hypothermia prevented -> P
        state = fsm.reduce(state, MarchEvent.UpdatePainScore(7))  // P: pain = 7
        state = fsm.reduce(state, MarchEvent.AnswerBinary(true))  // P -> E

        assertEquals(MarchStage.EVACUATION_CARD, state.currentStage)
        assertEquals(7, state.painScore)
        assertEquals(RecommendedWidget.DD1380_SUMMARY, fsm.describeCurrentStage(state).recommendedWidget)

        val card = state.toCasualtyCardEntity(
            battleRosterNumber = "UA-042",
            casualtyName = "Олександр Коваленко",
            medicationsAdministered = "Парацетамол 1000 мг, Мелоксикам 15 мг"
        )
        assertEquals("UA-042", card.battleRosterNumber)
        assertEquals(7, card.painScore)
        assertTrue(card.activeHemorrhage)
        assertFalse(card.penetratingTorsoTrauma)
        assertTrue(card.tourniquetApplied)
        assertEquals("Ліва рука", card.tourniquetLocation)
        assertEquals(1_750_000_000_000L, card.tourniquetAppliedAtEpochMs)
        assertTrue(card.avpuLevel.startsWith("A"))
    }

    @Test
    fun externalTier1Triggers_jumpImmediatelyToEmergencyStates() {
        val base = CasualtyClinicalState()

        val hemorrhage = fsm.reduce(base, MarchEvent.ApplyExternalTrigger(ClinicalTrigger.MASSIVE_HEMORRHAGE))
        assertEquals(MarchStage.MASSIVE_HEMORRHAGE, hemorrhage.currentStage)
        assertEquals(true, hemorrhage.hasMassiveHemorrhage)
        assertEquals(RecommendedWidget.TOURNIQUET_TIMER, fsm.describeCurrentStage(hemorrhage).recommendedWidget)

        val cardiacArrest = fsm.reduce(base, MarchEvent.ApplyExternalTrigger(ClinicalTrigger.NO_BREATHING_OR_PULSE))
        assertEquals(MarchStage.RESPIRATION, cardiacArrest.currentStage)
        assertEquals(false, cardiacArrest.isBreathing)
        assertEquals(false, cardiacArrest.hasPulse)
        assertEquals(RecommendedWidget.CPR_METRONOME, fsm.describeCurrentStage(cardiacArrest).recommendedWidget)

        val chestTrauma = fsm.reduce(base, MarchEvent.ApplyExternalTrigger(ClinicalTrigger.PENETRATING_TORSO_TRAUMA))
        assertEquals(MarchStage.RESPIRATION, chestTrauma.currentStage)
        assertEquals(true, chestTrauma.hasPenetratingTorsoTrauma)
    }

    @Test
    fun reset_preservesSyncedPatientProfileAllergiesAndDiagnoses() {
        val synced = fsm.reduce(
            CasualtyClinicalState(),
            MarchEvent.SyncPatientProfile(
                allergies = listOf("Пеніцилін", "сульфаніламіди"),
                diagnoses = listOf("Цукровий діабет 1 типу")
            )
        )
        val bleeding = fsm.reduce(synced, MarchEvent.AnswerBinary(true))
        val reset = fsm.reduce(bleeding, MarchEvent.Reset)

        assertEquals(MarchStage.MASSIVE_HEMORRHAGE, reset.currentStage)
        assertNull(reset.hasMassiveHemorrhage)
        assertEquals(listOf("Пеніцилін", "сульфаніламіди"), reset.patientAllergies)
        assertEquals(listOf("Цукровий діабет 1 типу"), reset.patientDiagnoses)
    }
}
