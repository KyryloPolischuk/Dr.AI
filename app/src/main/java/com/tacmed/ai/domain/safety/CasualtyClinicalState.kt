package com.tacmed.ai.domain.safety

import com.tacmed.ai.data.local.entity.CasualtyCardEntity

/**
 * Deterministic TCCC M.A.R.C.H. Finite State Machine stages plus CWMP analgesia and DD Form 1380 handoff.
 */
enum class MarchStage(
    val code: String,
    val titleUk: String,
    val orderIndex: Int
) {
    MASSIVE_HEMORRHAGE("M", "Масивна кровотеча", 0),
    AIRWAY("A", "Дихальні шляхи", 1),
    RESPIRATION("R", "Дихання", 2),
    CIRCULATION("C", "Кровообіг та шок", 3),
    HYPOTHERMIA_HEAD("H", "Гіпотермія та ЧМТ", 4),
    PAIN_AND_MEDICATION("P", "Знеболення (CWMP/IFAK)", 5),
    EVACUATION_CARD("E", "Картка пораненого (DD 1380)", 6);

    fun nextStage(): MarchStage? = entries.firstOrNull { it.orderIndex == orderIndex + 1 }
}

/**
 * Interactive Compose widgets triggered deterministically by M.A.R.C.H. FSM states or Tier 1 reflexes.
 */
enum class RecommendedWidget {
    NONE,
    TOURNIQUET_TIMER,
    CPR_METRONOME,
    PAIN_SLIDER,
    DD1380_SUMMARY
}

/**
 * External clinical triggers emitted by the Tier 1 Reflex Matcher to jump or update the FSM state.
 */
enum class ClinicalTrigger {
    MASSIVE_HEMORRHAGE,
    NO_BREATHING_OR_PULSE,
    PENETRATING_TORSO_TRAUMA,
    UNCONSCIOUS_CASUALTY
}

/**
 * Immutable clinical state of the active casualty during triage.
 * Nullable booleans represent unassessed clinical parameters; the Safety Gatekeeper
 * treats unassessed states fail-safely (blocking risky drugs until confirmed safe).
 */
data class CasualtyClinicalState(
    val currentStage: MarchStage = MarchStage.MASSIVE_HEMORRHAGE,
    val hasMassiveHemorrhage: Boolean? = null,
    val isBleedingControlled: Boolean = false,
    val tourniquetApplied: Boolean = false,
    val tourniquetLocation: String? = null,
    val tourniquetAppliedAtEpochMs: Long? = null,
    val isConscious: Boolean? = null,
    val isAirwayPatent: Boolean? = null,
    val isBreathing: Boolean? = null,
    val hasPulse: Boolean? = null,
    val hasPenetratingTorsoTrauma: Boolean? = null,
    val chestSealApplied: Boolean = false,
    val hasShockSigns: Boolean? = null,
    val hypothermiaPrevented: Boolean = false,
    val painScore: Int = 0,
    val cprCyclesCompleted: Int = 0,
    val patientAllergies: List<String> = emptyList(),
    val patientDiagnoses: List<String> = emptyList(),
    val completedStages: Set<MarchStage> = emptySet(),
    val interventionsLog: List<String> = emptyList(),
    val blockedMedicationsLog: List<String> = emptyList(),
    val escalationCount: Int = 0,
    val activeFeedbackUk: String? = null
) {
    /**
     * Derives AVPU consciousness grade for DD Form 1380.
     */
    fun deriveAvpuLevel(): String = when {
        isConscious == true -> "A (Притомний)"
        isConscious == false && isBreathing == false -> "U (Непритомний, без дихання)"
        isConscious == false -> "U (Непритомний)"
        else -> "Не оцінено"
    }

    /**
     * Converts the current clinical triage state into a persistable TCCC Casualty Card (DD Form 1380).
     */
    fun toCasualtyCardEntity(
        battleRosterNumber: String = "UA-TCCC-${System.currentTimeMillis() % 10000}",
        casualtyName: String = "Поранений (неідентифікований)",
        mechanismOfInjury: String = "Бойова / екстрена травма",
        injuryLocation: String = tourniquetLocation ?: if (hasPenetratingTorsoTrauma == true) "Грудна клітка / тулуб" else "Не уточнено",
        medicationsAdministered: String = "",
        notes: String = interventionsLog.joinToString("; "),
        chatHistoryJson: String = "[]",
        timestampEpochMs: Long = System.currentTimeMillis()
    ): CasualtyCardEntity = CasualtyCardEntity(
        battleRosterNumber = battleRosterNumber,
        casualtyName = casualtyName,
        timestampEpochMs = timestampEpochMs,
        mechanismOfInjury = mechanismOfInjury,
        injuryLocation = injuryLocation,
        avpuLevel = deriveAvpuLevel(),
        painScore = painScore.coerceIn(0, 10),
        activeHemorrhage = hasMassiveHemorrhage == true,
        penetratingTorsoTrauma = hasPenetratingTorsoTrauma == true,
        tourniquetApplied = tourniquetApplied,
        tourniquetLocation = tourniquetLocation,
        tourniquetAppliedAtEpochMs = tourniquetAppliedAtEpochMs,
        airwayIntervention = when {
            isAirwayPatent == true && isConscious == false -> "Прохідність відновлено (НФА / стабільне положення)"
            isAirwayPatent == true -> "Дихальні шляхи прохідні"
            else -> null
        },
        chestSealApplied = chestSealApplied,
        cprCyclesCompleted = cprCyclesCompleted,
        medicationsAdministered = medicationsAdministered,
        blockedMedicationsLog = blockedMedicationsLog.joinToString("; "),
        marchStageReached = "${currentStage.code} — ${currentStage.titleUk}",
        notes = notes,
        chatHistoryJson = chatHistoryJson
    )
}
