package com.tacmed.ai.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Single-row local medical passport stored offline in Room.
 * Allergies and diagnoses are injected into the Safety Gatekeeper and Tier 3 LLM context.
 */
@Entity(tableName = "medical_profile")
data class MedicalProfileEntity(
    @PrimaryKey
    val id: Int = SINGLETON_ID,
    val fullName: String,
    val age: Int,
    val heightCm: Int,
    val weightKg: Int,
    val bloodType: String,
    val allergies: String,
    val specialDiagnoses: String,
    val emergencyNotes: String,
    val updatedAtEpochMs: Long
) {
    /**
     * Parses comma- or semicolon-delimited allergies into normalized non-blank tokens.
     */
    fun allergyList(): List<String> =
        allergies.split(',', ';', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    /**
     * Parses comma- or semicolon-delimited special diagnoses into normalized non-blank tokens.
     */
    fun diagnosisList(): List<String> =
        specialDiagnoses.split(',', ';', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    companion object {
        const val SINGLETON_ID: Int = 1

        fun defaultMockProfile(nowMs: Long = System.currentTimeMillis()): MedicalProfileEntity =
            MedicalProfileEntity(
                id = SINGLETON_ID,
                fullName = "Олександр Коваленко",
                age = 28,
                heightCm = 180,
                weightKg = 82,
                bloodType = "O(I) Rh+",
                allergies = "Пеніцилін, сульфаніламіди",
                specialDiagnoses = "Цукровий діабет 1 типу (інсулінозалежний)",
                emergencyNotes = "Постійно має при собі інсулінову шприц-ручку та швидкі вуглеводи. При сплутаності свідомості перевірити глюкозу.",
                updatedAtEpochMs = nowMs
            )
    }
}
