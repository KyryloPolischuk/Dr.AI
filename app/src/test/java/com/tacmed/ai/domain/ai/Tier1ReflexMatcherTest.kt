package com.tacmed.ai.domain.ai

import com.tacmed.ai.domain.safety.ClinicalTrigger
import com.tacmed.ai.domain.safety.MarchStage
import com.tacmed.ai.domain.safety.RecommendedWidget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class Tier1ReflexMatcherTest {

    private lateinit var matcher: Tier1ReflexMatcher

    @Before
    fun setUp() {
        matcher = Tier1ReflexMatcher()
    }

    @Test
    fun massiveHemorrhageMarkers_matchImmediatelyWithTourniquetWidget() {
        val phrases = listOf(
            "масивна кровотеча",
            "МАСИВНА КРОВОТЕЧА з правої ноги!",
            "З рани фонтанує кров, артеріальна кровотеча",
            "Травматична ампутація стопи, потрібно терміново турнікет"
        )

        phrases.forEach { query ->
            val result = matcher.match(query)
            assertNotNull("Expected Tier 1 match for: $query", result)
            assertEquals(MarchStage.MASSIVE_HEMORRHAGE, result!!.marchStage)
            assertEquals(ClinicalTrigger.MASSIVE_HEMORRHAGE, result.clinicalTrigger)
            assertEquals(RecommendedWidget.TOURNIQUET_TIMER, result.recommendedWidget)
            assertTrue("Expected <20ms latency, got ${result.latencyMs}ms", result.latencyMs < 20.0)
        }
    }

    @Test
    fun noPulseAndNotBreathingMarkers_matchImmediatelyWithCprMetronome() {
        val phrases = listOf(
            "немає пульсу",
            "не дихає",
            "Поранений не дихає та немає пульсу!",
            "Зупинка серця, потрібна негайна СЛР"
        )

        phrases.forEach { query ->
            val result = matcher.match(query)
            assertNotNull("Expected Tier 1 match for: $query", result)
            assertEquals(MarchStage.RESPIRATION, result!!.marchStage)
            assertEquals(ClinicalTrigger.NO_BREATHING_OR_PULSE, result.clinicalTrigger)
            assertEquals(RecommendedWidget.CPR_METRONOME, result.recommendedWidget)
            assertTrue("Expected <20ms latency, got ${result.latencyMs}ms", result.latencyMs < 20.0)
        }
    }

    @Test
    fun penetratingChestTrauma_matchesAndBlocksOralMedsInDirective() {
        val result = matcher.match("У пораненого проникаюче поранення грудей, свистить повітря в рані")

        assertNotNull(result)
        assertEquals(MarchStage.RESPIRATION, result!!.marchStage)
        assertEquals(ClinicalTrigger.PENETRATING_TORSO_TRAUMA, result.clinicalTrigger)
        assertTrue(result.directiveUk.contains("оклюзійну наліпку", ignoreCase = true))
        assertTrue(result.latencyMs < 20.0)
    }

    @Test
    fun unconsciousMarker_matchesAirwayProtocol() {
        val result = matcher.match("Боєць непритомний після удару")

        assertNotNull(result)
        assertEquals(MarchStage.AIRWAY, result!!.marchStage)
        assertEquals(ClinicalTrigger.UNCONSCIOUS_CASUALTY, result.clinicalTrigger)
        assertTrue(result.latencyMs < 20.0)
    }

    @Test
    fun nonCriticalQueries_returnNullToCascadeToTier2AndTier3() {
        val nonCritical = listOf(
            "невеликий термічний опік на долоні",
            "перелом лівої руки, як накласти шину",
            "болить голова та слабкість після переходу",
            ""
        )

        nonCritical.forEach { query ->
            assertNull("Should not trigger Tier 1 reflex for: $query", matcher.match(query))
        }
    }

    @Test
    fun latencyBenchmark_strictlyUnder20MsAcross100Iterations() {
        val criticalQueries = listOf(
            "масивна кровотеча",
            "немає пульсу",
            "не дихає",
            "відкритий пневмоторакс",
            "поранений непритомний"
        )

        // Warmup JVM JIT
        repeat(20) {
            criticalQueries.forEach { matcher.match(it) }
        }

        var maxLatencyMs = 0.0
        var totalLatencyMs = 0.0
        var count = 0

        repeat(100) {
            for (query in criticalQueries) {
                val match = matcher.match(query)
                assertNotNull(match)
                if (match!!.latencyMs > maxLatencyMs) {
                    maxLatencyMs = match.latencyMs
                }
                totalLatencyMs += match.latencyMs
                count++
            }
        }

        val averageMs = totalLatencyMs / count
        assertTrue(
            "Tier 1 max latency must be <20ms, was %.3f ms (avg %.3f ms)".format(maxLatencyMs, averageMs),
            maxLatencyMs < 20.0
        )
    }
}
