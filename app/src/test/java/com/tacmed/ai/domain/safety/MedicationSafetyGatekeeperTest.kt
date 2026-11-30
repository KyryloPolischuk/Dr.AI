package com.tacmed.ai.domain.safety

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MedicationSafetyGatekeeperTest {

    private lateinit var gatekeeper: MedicationSafetyGatekeeper

    @Before
    fun setUp() {
        gatekeeper = MedicationSafetyGatekeeper()
    }

    @Test
    fun nsaids_strictlyBlockedDuringActiveHemorrhage() {
        val state = CasualtyClinicalState(
            hasMassiveHemorrhage = true,
            isConscious = true,
            hasPenetratingTorsoTrauma = false
        )

        val verdict = gatekeeper.evaluateProtocol(state)

        assertEquals(MedicationDecision.BLOCKED, verdict.nonSelectiveNsaids.decision)
        assertTrue(SafetyBlockReason.NSAID_DURING_HEMORRHAGE in verdict.nonSelectiveNsaids.reasons)
        assertTrue(verdict.hasHardBlock)

        // Meanwhile CWMP/IFAK (Paracetamol + Meloxicam) is permitted because conscious & no torso trauma
        assertEquals(MedicationDecision.PERMITTED, verdict.cwmpParacetamol.decision)
        assertEquals(MedicationDecision.PERMITTED, verdict.cwmpMeloxicam.decision)
    }

    @Test
    fun nsaids_failSafeBlockedWhenHemorrhageNotAssessed() {
        val state = CasualtyClinicalState(
            hasMassiveHemorrhage = null,
            isConscious = true,
            hasPenetratingTorsoTrauma = false
        )

        val verdict = gatekeeper.evaluateProtocol(state)

        assertEquals(MedicationDecision.BLOCKED, verdict.nonSelectiveNsaids.decision)
        assertTrue(SafetyBlockReason.NSAID_TRAUMA_HEMORRHAGE_UNCONFIRMED in verdict.nonSelectiveNsaids.reasons)
    }

    @Test
    fun cwmpIfak_permittedOnlyWhenConsciousAndNoPenetratingTorsoTrauma() {
        val safeState = CasualtyClinicalState(
            hasMassiveHemorrhage = false,
            isConscious = true,
            hasPenetratingTorsoTrauma = false
        )
        val safeVerdict = gatekeeper.evaluateProtocol(safeState)
        assertEquals(MedicationDecision.PERMITTED, safeVerdict.cwmpParacetamol.decision)
        assertEquals(MedicationDecision.PERMITTED, safeVerdict.cwmpMeloxicam.decision)
        assertNotNull(safeVerdict.cwmpParacetamol.dosageUk)
        assertNotNull(safeVerdict.cwmpMeloxicam.dosageUk)
    }

    @Test
    fun cwmpIfak_blockedWhenCasualtyIsUnconscious() {
        val unconsciousState = CasualtyClinicalState(
            hasMassiveHemorrhage = false,
            isConscious = false,
            hasPenetratingTorsoTrauma = false
        )

        val verdict = gatekeeper.evaluateProtocol(unconsciousState)

        assertEquals(MedicationDecision.BLOCKED, verdict.cwmpParacetamol.decision)
        assertEquals(MedicationDecision.BLOCKED, verdict.cwmpMeloxicam.decision)
        assertTrue(SafetyBlockReason.ORAL_MED_UNCONSCIOUS in verdict.cwmpParacetamol.reasons)
        assertTrue(SafetyBlockReason.ORAL_MED_UNCONSCIOUS in verdict.cwmpMeloxicam.reasons)
        assertNull(verdict.cwmpParacetamol.dosageUk)
        assertNull(verdict.cwmpMeloxicam.dosageUk)
    }

    @Test
    fun cwmpIfak_blockedWhenPenetratingTorsoTraumaPresent() {
        val torsoTraumaState = CasualtyClinicalState(
            hasMassiveHemorrhage = false,
            isConscious = true,
            hasPenetratingTorsoTrauma = true
        )

        val verdict = gatekeeper.evaluateProtocol(torsoTraumaState)

        assertEquals(MedicationDecision.BLOCKED, verdict.cwmpParacetamol.decision)
        assertEquals(MedicationDecision.BLOCKED, verdict.cwmpMeloxicam.decision)
        assertTrue(SafetyBlockReason.ORAL_MED_PENETRATING_TORSO_TRAUMA in verdict.cwmpParacetamol.reasons)
        assertTrue(SafetyBlockReason.ORAL_MED_PENETRATING_TORSO_TRAUMA in verdict.cwmpMeloxicam.reasons)
    }

    @Test
    fun cwmpIfak_blockedWhenConsciousnessOrTorsoStatusUnassessed() {
        val unassessedState = CasualtyClinicalState(
            hasMassiveHemorrhage = false,
            isConscious = null,
            hasPenetratingTorsoTrauma = null
        )

        val verdict = gatekeeper.evaluateProtocol(unassessedState)

        assertEquals(MedicationDecision.BLOCKED, verdict.cwmpParacetamol.decision)
        assertEquals(MedicationDecision.BLOCKED, verdict.cwmpMeloxicam.decision)
        assertTrue(SafetyBlockReason.CONSCIOUSNESS_OR_TORSO_UNASSESSED in verdict.cwmpParacetamol.reasons)
    }

    @Test
    fun enforceSafetyOnResponse_overridesLlmRecommendingIbuprofenAndAspirinDuringHemorrhage() {
        val state = CasualtyClinicalState(
            hasMassiveHemorrhage = true,
            isConscious = true,
            hasPenetratingTorsoTrauma = false
        )
        val unsafeLlmOutput = "Для зменшення болю дайте пораненому Ібупрофен 400 мг або Аспірин."

        val sanitized = gatekeeper.enforceSafetyOnResponse(unsafeLlmOutput, state)

        assertTrue(sanitized.wasOverridden)
        assertTrue(sanitized.detectedUnsafeTerms.any { it.equals("Ібупрофен", ignoreCase = true) })
        assertTrue(sanitized.detectedUnsafeTerms.any { it.equals("Аспірин", ignoreCase = true) })
        assertTrue(SafetyBlockReason.NSAID_DURING_HEMORRHAGE in sanitized.overrideReasons)
        assertNotNull(sanitized.overrideBannerUk)
        assertTrue(sanitized.safeTextUk.contains("БЛОКУВАННЯ БЕЗПЕКИ"))
        assertTrue(sanitized.safeTextUk.contains("ЗАБЛОКОВАНО GATEKEEPER"))
    }

    @Test
    fun enforceSafetyOnResponse_overridesLlmRecommendingCwmpForPenetratingTorsoTrauma() {
        val state = CasualtyClinicalState(
            hasMassiveHemorrhage = false,
            isConscious = true,
            hasPenetratingTorsoTrauma = true
        )
        val unsafeLlmOutput = "При болю прийміть Парацетамол 1000 мг та Мелоксикам 15 мг із аптечки IFAK."

        val sanitized = gatekeeper.enforceSafetyOnResponse(unsafeLlmOutput, state)

        assertTrue(sanitized.wasOverridden)
        assertTrue(SafetyBlockReason.ORAL_MED_PENETRATING_TORSO_TRAUMA in sanitized.overrideReasons)
        assertTrue(sanitized.safeTextUk.contains("проникаюче поранення тулуба"))
    }

    @Test
    fun enforceSafetyOnResponse_overridesLlmRecommendingAllergenicAntibioticFromProfile() {
        val state = CasualtyClinicalState(
            hasMassiveHemorrhage = false,
            isConscious = true,
            hasPenetratingTorsoTrauma = false,
            patientAllergies = listOf("Пеніцилін", "сульфаніламіди")
        )
        val unsafeLlmOutput = "Для профілактики інфекції призначте Амоксицилін 500 мг."

        val sanitized = gatekeeper.enforceSafetyOnResponse(unsafeLlmOutput, state)

        assertTrue(sanitized.wasOverridden)
        assertTrue(SafetyBlockReason.PATIENT_ALLERGY_CONFLICT in sanitized.overrideReasons)
        assertTrue(sanitized.detectedUnsafeTerms.any { it.contains("Амоксицилін", ignoreCase = true) })
    }

    @Test
    fun enforceSafetyOnResponse_allowsSafeProtocolWithExplicitProhibitionAndValidCwmp() {
        val state = CasualtyClinicalState(
            hasMassiveHemorrhage = true,
            isConscious = true,
            hasPenetratingTorsoTrauma = false
        )
        val safeOutput = "Заборонено давати Ібупрофен та Аспірин при кровотечі. " +
            "Оскільки поранений у свідомості та без проникаючої травми тулуба, допустимий Парацетамол 1000 мг і Мелоксикам 15 мг."

        val sanitized = gatekeeper.enforceSafetyOnResponse(safeOutput, state)

        assertFalse(sanitized.wasOverridden)
        assertEquals(safeOutput, sanitized.safeTextUk)
        assertNull(sanitized.overrideBannerUk)
    }

    @Test
    fun cwmpBlocked_whenPatientAllergicToParacetamol() {
        val state = CasualtyClinicalState(
            hasMassiveHemorrhage = false,
            isConscious = true,
            hasPenetratingTorsoTrauma = false,
            patientAllergies = listOf("Парацетамол")
        )

        val verdict = gatekeeper.evaluateProtocol(state)

        assertEquals(MedicationDecision.BLOCKED, verdict.cwmpParacetamol.decision)
        assertTrue(SafetyBlockReason.PATIENT_ALLERGY_CONFLICT in verdict.cwmpParacetamol.reasons)
        assertEquals(MedicationDecision.PERMITTED, verdict.cwmpMeloxicam.decision)
    }
}
