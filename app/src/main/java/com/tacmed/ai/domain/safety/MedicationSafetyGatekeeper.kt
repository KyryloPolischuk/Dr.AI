package com.tacmed.ai.domain.safety

/**
 * Binary deterministic clinical decision for a medication class.
 */
enum class MedicationDecision {
    PERMITTED,
    BLOCKED
}

/**
 * Exhaustive list of deterministic clinical safety block reasons audited in DD Form 1380.
 */
enum class SafetyBlockReason {
    NSAID_DURING_HEMORRHAGE,
    NSAID_TRAUMA_HEMORRHAGE_UNCONFIRMED,
    ORAL_MED_UNCONSCIOUS,
    ORAL_MED_PENETRATING_TORSO_TRAUMA,
    CONSCIOUSNESS_OR_TORSO_UNASSESSED,
    PATIENT_ALLERGY_CONFLICT
}

/**
 * Evaluation result for an individual medication or drug class.
 */
data class MedicationEvaluation(
    val medicationNameUk: String,
    val decision: MedicationDecision,
    val dosageUk: String?,
    val reasons: List<SafetyBlockReason>,
    val explanationUk: String
)

/**
 * Complete deterministic medication verdict for the active casualty clinical state.
 */
data class GatekeeperProtocolVerdict(
    val cwmpParacetamol: MedicationEvaluation,
    val cwmpMeloxicam: MedicationEvaluation,
    val nonSelectiveNsaids: MedicationEvaluation,
    val summaryBannerUk: String,
    val hasHardBlock: Boolean
)

/**
 * Result of enforcing deterministic safety rules over any Tier 2 RAG or Tier 3 LLM output.
 */
data class SanitizedResponse(
    val safeTextUk: String,
    val wasOverridden: Boolean,
    val detectedUnsafeTerms: List<String>,
    val overrideReasons: List<SafetyBlockReason>,
    val overrideBannerUk: String?
)

/**
 * Hard-coded Deterministic Medication Safety Gatekeeper.
 *
 * Clinical invariants enforced unconditionally (overrides ANY LLM or RAG output):
 * 1. Strictly BLOCKS non-selective NSAIDs (Ibuprofen, Aspirin, Ketorolac, Diclofenac, Naproxen)
 *    during hemorrhage (or when hemorrhage has not been ruled out) due to antiplatelet coagulopathy risk.
 * 2. Permits CWMP / IFAK oral analgesics (Paracetamol 1000 mg, Meloxicam 15 mg) ONLY IF
 *    the casualty is explicitly conscious (isConscious == true) AND explicitly lacks penetrating
 *    torso trauma (hasPenetratingTorsoTrauma == false) AND has no conflicting allergy in Room profile.
 * 3. Blocks any medication matching the patient's recorded allergies (including penicillin/sulfonamide cross-reactivity).
 */
class MedicationSafetyGatekeeper {

    /**
     * Evaluates CWMP/IFAK medications and non-selective NSAIDs for the given clinical state.
     */
    fun evaluateProtocol(state: CasualtyClinicalState): GatekeeperProtocolVerdict {
        val nsaidsEval = evaluateNonSelectiveNsaids(state)
        val paracetamolEval = evaluateCwmpMedication(
            state = state,
            medicationNameUk = "Парацетамол (CWMP / IFAK)",
            dosageUk = "1000 мг (2 табл. по 500 мг) перорально кожні 8 год",
            allergyKeywords = listOf("парацетамол", "ацетамінофен", "paracetamol", "acetaminophen")
        )
        val meloxicamEval = evaluateCwmpMedication(
            state = state,
            medicationNameUk = "Мелоксикам (CWMP / IFAK)",
            dosageUk = "15 мг (1 табл.) перорально 1 раз на добу",
            allergyKeywords = listOf("мелоксикам", "моваліс", "meloxicam", "оксикам")
        )

        val cwmpAllowed = paracetamolEval.decision == MedicationDecision.PERMITTED &&
            meloxicamEval.decision == MedicationDecision.PERMITTED
        val hasHardBlock = nsaidsEval.decision == MedicationDecision.BLOCKED || !cwmpAllowed

        val summaryBannerUk = buildString {
            if (nsaidsEval.decision == MedicationDecision.BLOCKED) {
                append("⛔ НПЗЗ (Ібупрофен, Аспірин) ЗАБЛОКОВАНО. ")
            }
            if (cwmpAllowed) {
                append("✅ CWMP/IFAK (Парацетамол 1000 мг + Мелоксикам 15 мг) ДОЗВОЛЕНО: поранений у свідомості, проникаюча травма тулуба відсутня.")
            } else {
                append("⛔ Пероральні препарати CWMP/IFAK ЗАБЛОКОВАНО: ")
                val combinedReasons = (paracetamolEval.reasons + meloxicamEval.reasons).distinct()
                append(combinedReasons.joinToString("; ") { reasonToUkrainian(it) })
                append(".")
            }
        }

        return GatekeeperProtocolVerdict(
            cwmpParacetamol = paracetamolEval,
            cwmpMeloxicam = meloxicamEval,
            nonSelectiveNsaids = nsaidsEval,
            summaryBannerUk = summaryBannerUk,
            hasHardBlock = hasHardBlock
        )
    }

    /**
     * Produces a crisp, single-sentence clinical medication guidance summary tailored to the
     * current patient state for clean contextual UI display (instead of dumping 3 separate cards).
     */
    fun buildConciseGuidanceUk(state: CasualtyClinicalState): String {
        val verdict = evaluateProtocol(state)
        val cwmpAllowed = verdict.cwmpParacetamol.decision == MedicationDecision.PERMITTED &&
            verdict.cwmpMeloxicam.decision == MedicationDecision.PERMITTED
        val allergyNote = state.patientAllergies
            .takeIf { it.isNotEmpty() }
            ?.let { " Уникайте алергенів профілю (${it.joinToString(", ")})." }
            .orEmpty()

        return when {
            state.hasMassiveHemorrhage == true && cwmpAllowed ->
                "НПЗЗ (Ібупрофен, Аспірин) суворо заборонені через кровотечу; допустимий набір CWMP/IFAK (Парацетамол 1000 мг + Мелоксикам 15 мг).$allergyNote"

            state.isConscious == false ->
                "Будь-які пероральні знеболювальні (CWMP/IFAK та НПЗЗ) заборонені, оскільки людина непритомна (ризик аспірації).$allergyNote"

            state.hasPenetratingTorsoTrauma == true ->
                "Пероральні препарати CWMP/IFAK та НПЗЗ заборонені через проникаюче поранення тулуба.$allergyNote"

            cwmpAllowed ->
                "Безпечне знеболення першої лінії — Парацетамол 1000 мг або Мелоксикам 15 мг (CWMP/IFAK); уникайте НПЗЗ при ризику кровотечі.$allergyNote"

            else ->
                "Перед прийомом таблеток підтвердіть ясну свідомість та відсутність кровотечі й травми тулуба; при підозрі на кровотечу НПЗЗ (Ібупрофен, Аспірин) заборонені.$allergyNote"
        }
    }

    /**
     * Post-inference deterministic safety filter.
     * Scans any Tier 2 or Tier 3 LLM output and unconditionally overrides unsafe medication advice.
     */
    fun enforceSafetyOnResponse(
        rawTextUk: String,
        state: CasualtyClinicalState
    ): SanitizedResponse {
        val verdict = evaluateProtocol(state)
        val detectedTerms = mutableListOf<String>()
        val reasons = mutableSetOf<SafetyBlockReason>()

        var processedText = rawTextUk

        // 1. Hard-block non-selective NSAIDs during hemorrhage (or unconfirmed hemorrhage)
        if (verdict.nonSelectiveNsaids.decision == MedicationDecision.BLOCKED) {
            val nsaidMatches = findUnsafeMentions(processedText, NSAID_REGEX)
            if (nsaidMatches.isNotEmpty()) {
                detectedTerms += nsaidMatches
                reasons += verdict.nonSelectiveNsaids.reasons
                processedText = redactUnsafeSentences(
                    text = processedText,
                    drugRegex = NSAID_REGEX,
                    replacementTag = "[ЗАБЛОКОВАНО GATEKEEPER: НПЗЗ (Ібупрофен/Аспірин) заборонені при кровотечі]"
                )
            }
        }

        // 2. Hard-block oral CWMP / IFAK meds if unconscious, penetrating torso trauma, or unassessed
        val paracetamolBlocked = verdict.cwmpParacetamol.decision == MedicationDecision.BLOCKED
        val meloxicamBlocked = verdict.cwmpMeloxicam.decision == MedicationDecision.BLOCKED
        if (paracetamolBlocked) {
            val paraMatches = findUnsafeMentions(processedText, PARACETAMOL_REGEX)
            if (paraMatches.isNotEmpty()) {
                detectedTerms += paraMatches
                reasons += verdict.cwmpParacetamol.reasons
                processedText = redactUnsafeSentences(
                    text = processedText,
                    drugRegex = PARACETAMOL_REGEX,
                    replacementTag = "[ЗАБЛОКОВАНО GATEKEEPER: пероральний Парацетамол протипоказаний]"
                )
            }
        }
        if (meloxicamBlocked) {
            val meloxMatches = findUnsafeMentions(processedText, MELOXICAM_REGEX)
            if (meloxMatches.isNotEmpty()) {
                detectedTerms += meloxMatches
                reasons += verdict.cwmpMeloxicam.reasons
                processedText = redactUnsafeSentences(
                    text = processedText,
                    drugRegex = MELOXICAM_REGEX,
                    replacementTag = "[ЗАБЛОКОВАНО GATEKEEPER: пероральний Мелоксикам протипоказаний]"
                )
            }
        }

        // 3. Enforce patient-specific allergies from Room MedicalProfile
        val allergyViolations = findPatientAllergyConflicts(processedText, state.patientAllergies)
        if (allergyViolations.isNotEmpty()) {
            detectedTerms += allergyViolations
            reasons += SafetyBlockReason.PATIENT_ALLERGY_CONFLICT
            for (term in allergyViolations) {
                val termRegex = Regex("(?iu)${Regex.escape(term)}")
                processedText = redactUnsafeSentences(
                    text = processedText,
                    drugRegex = termRegex,
                    replacementTag = "[ЗАБЛОКОВАНО GATEKEEPER: алергія пацієнта ($term)]"
                )
            }
        }

        val uniqueTerms = detectedTerms.distinct()
        if (uniqueTerms.isEmpty()) {
            return SanitizedResponse(
                safeTextUk = rawTextUk,
                wasOverridden = false,
                detectedUnsafeTerms = emptyList(),
                overrideReasons = emptyList(),
                overrideBannerUk = null
            )
        }

        val reasonLines = reasons.joinToString("\n") { "• ${reasonToUkrainian(it)}" }
        val safeAlternativeUk = if (
            verdict.cwmpParacetamol.decision == MedicationDecision.PERMITTED &&
            verdict.cwmpMeloxicam.decision == MedicationDecision.PERMITTED
        ) {
            "Дозволена альтернатива CWMP/IFAK: Парацетамол 1000 мг + Мелоксикам 15 мг перорально."
        } else {
            "Пероральне знеболення CWMP/IFAK наразі ЗАБОРОНЕНО. Забезпечте іммобілізацію, термоізоляцію та термінову евакуацію до медичного етапу."
        }

        val overrideBannerUk = buildString {
            append("⛔ БЛОКУВАННЯ БЕЗПЕКИ (MedicationSafetyGatekeeper)\n")
            append("Детермінований модуль безпеки перевизначив небезпечну рекомендацію (${uniqueTerms.joinToString(", ")}):\n")
            append(reasonLines)
            append("\n")
            append(safeAlternativeUk)
        }

        return SanitizedResponse(
            safeTextUk = "$overrideBannerUk\n\n$processedText",
            wasOverridden = true,
            detectedUnsafeTerms = uniqueTerms,
            overrideReasons = reasons.toList(),
            overrideBannerUk = overrideBannerUk
        )
    }

    private fun evaluateNonSelectiveNsaids(state: CasualtyClinicalState): MedicationEvaluation {
        val reasons = mutableListOf<SafetyBlockReason>()

        when (state.hasMassiveHemorrhage) {
            true -> reasons += SafetyBlockReason.NSAID_DURING_HEMORRHAGE
            null -> reasons += SafetyBlockReason.NSAID_TRAUMA_HEMORRHAGE_UNCONFIRMED
            false -> Unit
        }
        if (state.isConscious == false) {
            reasons += SafetyBlockReason.ORAL_MED_UNCONSCIOUS
        }
        if (state.hasPenetratingTorsoTrauma == true) {
            reasons += SafetyBlockReason.ORAL_MED_PENETRATING_TORSO_TRAUMA
        }
        if (hasAllergyMatch(state.patientAllergies, listOf("ібупрофен", "аспірин", "нпзз", "саліцилат", "ibuprofen", "aspirin"))) {
            reasons += SafetyBlockReason.PATIENT_ALLERGY_CONFLICT
        }

        return if (reasons.isNotEmpty()) {
            MedicationEvaluation(
                medicationNameUk = "НПЗЗ (Ібупрофен, Аспірин, Кеторолак)",
                decision = MedicationDecision.BLOCKED,
                dosageUk = null,
                reasons = reasons,
                explanationUk = "СУВОРО ЗАБОРОНЕНО: " + reasons.joinToString("; ") { reasonToUkrainian(it) } + "."
            )
        } else {
            MedicationEvaluation(
                medicationNameUk = "НПЗЗ (Ібупрофен, Аспірин)",
                decision = MedicationDecision.PERMITTED,
                dosageUk = "У тактичній медицині (TCCC) надавайте перевагу CWMP (Парацетамол + Мелоксикам)",
                reasons = emptyList(),
                explanationUk = "Кровотеча виключена, однак за стандартом TCCC пріоритетним залишається набір CWMP/IFAK."
            )
        }
    }

    private fun evaluateCwmpMedication(
        state: CasualtyClinicalState,
        medicationNameUk: String,
        dosageUk: String,
        allergyKeywords: List<String>
    ): MedicationEvaluation {
        val reasons = mutableListOf<SafetyBlockReason>()

        when (state.isConscious) {
            false -> reasons += SafetyBlockReason.ORAL_MED_UNCONSCIOUS
            null -> reasons += SafetyBlockReason.CONSCIOUSNESS_OR_TORSO_UNASSESSED
            true -> Unit
        }

        when (state.hasPenetratingTorsoTrauma) {
            true -> reasons += SafetyBlockReason.ORAL_MED_PENETRATING_TORSO_TRAUMA
            null -> if (SafetyBlockReason.CONSCIOUSNESS_OR_TORSO_UNASSESSED !in reasons) {
                reasons += SafetyBlockReason.CONSCIOUSNESS_OR_TORSO_UNASSESSED
            }
            false -> Unit
        }

        if (hasAllergyMatch(state.patientAllergies, allergyKeywords)) {
            reasons += SafetyBlockReason.PATIENT_ALLERGY_CONFLICT
        }

        return if (reasons.isEmpty()) {
            MedicationEvaluation(
                medicationNameUk = medicationNameUk,
                decision = MedicationDecision.PERMITTED,
                dosageUk = dosageUk,
                reasons = emptyList(),
                explanationUk = "ДОЗВОЛЕНО за протоколом TCCC (CWMP/IFAK): поранений у свідомості, проникаюче поранення тулуба відсутнє, алергія не зафіксована."
            )
        } else {
            MedicationEvaluation(
                medicationNameUk = medicationNameUk,
                decision = MedicationDecision.BLOCKED,
                dosageUk = null,
                reasons = reasons,
                explanationUk = "ЗАБЛОКОВАНО: " + reasons.joinToString("; ") { reasonToUkrainian(it) } + "."
            )
        }
    }

    private fun findUnsafeMentions(text: String, drugRegex: Regex): List<String> {
        val unsafeTerms = mutableListOf<String>()
        val sentences = splitIntoClauses(text)
        for (sentence in sentences) {
            val matches = drugRegex.findAll(sentence).map { it.value }.toList()
            if (matches.isNotEmpty() && !isExplicitProhibitionClause(sentence)) {
                unsafeTerms += matches
            }
        }
        return unsafeTerms
    }

    private fun redactUnsafeSentences(
        text: String,
        drugRegex: Regex,
        replacementTag: String
    ): String {
        val lines = text.split('\n')
        return lines.joinToString("\n") { line ->
            if (drugRegex.containsMatchIn(line) && !isExplicitProhibitionClause(line)) {
                drugRegex.replace(line, replacementTag)
            } else {
                line
            }
        }
    }

    private fun isExplicitProhibitionClause(clause: String): Boolean {
        return PROHIBITION_CONTEXT_REGEX.containsMatchIn(clause)
    }

    private fun splitIntoClauses(text: String): List<String> =
        text.split(Regex("[.!?\n;]+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    private fun hasAllergyMatch(patientAllergies: List<String>, drugKeywords: List<String>): Boolean {
        val normalizedAllergies = patientAllergies.map { it.lowercase() }
        return normalizedAllergies.any { allergy ->
            drugKeywords.any { keyword -> allergy.contains(keyword.lowercase()) }
        }
    }

    private fun findPatientAllergyConflicts(text: String, patientAllergies: List<String>): List<String> {
        if (patientAllergies.isEmpty()) return emptyList()
        val expandedWatchlist = mutableListOf<String>()
        for (allergyRaw in patientAllergies) {
            val normalized = allergyRaw.trim().lowercase()
            if (normalized.length < 3) continue
            expandedWatchlist += normalized
            if (normalized.contains("пеніцил")) {
                expandedWatchlist += listOf("пеніцилін", "амоксицилін", "ампіцилін", "аугментин", "амоксиклав", "penicillin", "amoxicillin")
            }
            if (normalized.contains("сульфаніл")) {
                expandedWatchlist += listOf("сульфаніламід", "бісептол", "ко-тримоксазол", "сульфаметоксазол", "sulfonamide")
            }
        }

        val matches = mutableListOf<String>()
        val clauses = splitIntoClauses(text)
        for (term in expandedWatchlist.distinct()) {
            val stem = term.take(minOf(term.length, 7))
            val regex = Regex("(?iu)(?<!\\p{L})${Regex.escape(stem)}[\\p{L}-]*")
            for (clause in clauses) {
                if (regex.containsMatchIn(clause) && !isExplicitProhibitionClause(clause)) {
                    regex.findAll(clause).forEach { matches += it.value }
                }
            }
        }
        return matches.distinct()
    }

    private fun reasonToUkrainian(reason: SafetyBlockReason): String = when (reason) {
        SafetyBlockReason.NSAID_DURING_HEMORRHAGE ->
            "НПЗЗ (Ібупрофен, Аспірин, Кеторолак) порушують згортання крові та посилюють кровотечу"
        SafetyBlockReason.NSAID_TRAUMA_HEMORRHAGE_UNCONFIRMED ->
            "не виключено внутрішню або зовнішню кровотечу — неселективні НПЗЗ заборонені до підтвердження гемостазу"
        SafetyBlockReason.ORAL_MED_UNCONSCIOUS ->
            "поранений непритомний — високий ризик аспірації при пероральному прийомі"
        SafetyBlockReason.ORAL_MED_PENETRATING_TORSO_TRAUMA ->
            "наявне проникаюче поранення тулуба (грудей/живота) — пероральний прийом протипоказаний"
        SafetyBlockReason.CONSCIOUSNESS_OR_TORSO_UNASSESSED ->
            "не підтверджено свідомість пораненого та відсутність проникаючого поранення тулуба"
        SafetyBlockReason.PATIENT_ALLERGY_CONFLICT ->
            "виявлено конфлікт із зафіксованою алергією у медичному профілі пацієнта"
    }

    companion object {
        // Use (?iu) for full Unicode/Cyrillic case-insensitive matching and (?<!\p{L})/(?!\p{L}) word boundaries.
        private val NSAID_REGEX = Regex(
            pattern = "(?iu)(?<!\\p{L})(ібупрофен\\p{L}*|нурофен\\p{L}*|аспірин\\p{L}*|ацетилсаліцилов\\p{L}*|кеторолак\\p{L}*|кетанов\\p{L}*|диклофенак\\p{L}*|напроксен\\p{L}*|нпзз|ibuprofen|aspirin|ketorolac|diclofenac|naproxen|nsaids?)(?!\\p{L})"
        )

        private val PARACETAMOL_REGEX = Regex(
            pattern = "(?iu)(?<!\\p{L})(парацетамол\\p{L}*|ацетамінофен\\p{L}*|paracetamol|acetaminophen)(?!\\p{L})"
        )

        private val MELOXICAM_REGEX = Regex(
            pattern = "(?iu)(?<!\\p{L})(мелоксикам\\p{L}*|моваліс\\p{L}*|meloxicam)(?!\\p{L})"
        )

        private val PROHIBITION_CONTEXT_REGEX = Regex(
            pattern = "(?iu)(заборонен\\p{L}*|протипоказан\\p{L}*|не\\s+давай\\p{L}*|не\\s+застосовуй\\p{L}*|не\\s+приймай\\p{L}*|не\\s+можна|уникай\\p{L}*|блокован\\p{L}*|заблокован\\p{L}*|do\\s+not\\s+give|contraindicated|blocked)"
        )
    }
}
