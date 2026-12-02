package com.tacmed.ai.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * TCCC Casualty Card (DD Form 1380) log persisted locally in Room.
 * Captures mechanism of injury, M.A.R.C.H. interventions, tourniquet timing,
 * pain scale, medications administered, MedicationSafetyGatekeeper audit trail,
 * and the serialized full AI triage chat history for session replay.
 */
@Entity(tableName = "casualty_cards")
data class CasualtyCardEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val battleRosterNumber: String,
    val casualtyName: String,
    val timestampEpochMs: Long,
    val mechanismOfInjury: String,
    val injuryLocation: String,
    val avpuLevel: String,
    val painScore: Int,
    val pulseBpm: Int? = null,
    val respiratoryRate: Int? = null,
    val activeHemorrhage: Boolean,
    val penetratingTorsoTrauma: Boolean,
    val tourniquetApplied: Boolean,
    val tourniquetLocation: String? = null,
    val tourniquetAppliedAtEpochMs: Long? = null,
    val airwayIntervention: String? = null,
    val chestSealApplied: Boolean = false,
    val cprCyclesCompleted: Int = 0,
    val medicationsAdministered: String = "",
    val blockedMedicationsLog: String = "",
    val marchStageReached: String,
    val notes: String = "",
    val chatHistoryJson: String = "[]"
)

/**
 * Lightweight serializable representation of a chat message saved inside a DD Form 1380 card.
 */
@Serializable
data class SavedChatMessageDto(
    val isUser: Boolean,
    val textUk: String,
    val sourceQueryUk: String = "",
    val tierName: String? = null,
    val latencyMs: Double? = null,
    val protocolTitleUk: String? = null,
    val wasSafetyOverridden: Boolean = false,
    val showTourniquetWidget: Boolean = false,
    val showCprWidget: Boolean = false,
    val showMarchAssessment: Boolean = false,
    val showPainAndMedicationWidget: Boolean = false
)

object ChatHistoryCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    fun encode(messages: List<SavedChatMessageDto>): String =
        runCatching { json.encodeToString(messages) }.getOrDefault("[]")

    fun decode(rawJson: String): List<SavedChatMessageDto> {
        if (rawJson.isBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<SavedChatMessageDto>>(rawJson) }
            .getOrDefault(emptyList())
    }
}
