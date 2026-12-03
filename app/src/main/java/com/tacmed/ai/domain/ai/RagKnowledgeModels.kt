package com.tacmed.ai.domain.ai

import android.content.Context
import com.tacmed.ai.domain.safety.MarchStage
import com.tacmed.ai.domain.safety.RecommendedWidget
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Distinguishes combat/life-threatening trauma protocols (which warrant M.A.R.C.H.)
 * from everyday/general urgent medical conditions (e.g., vomiting, fever, headache, allergy).
 */
enum class ProtocolCategory {
    COMBAT_TRAUMA,
    GENERAL_URGENT
}

/**
 * Tailored action branch rendered when the user answers an interactive clarifying widget.
 */
@Serializable
data class ClarificationBranch(
    val stepsUk: List<String>,
    val urgencyWarningUk: String? = null,
    val minValue: Float? = null,
    val maxValue: Float? = null
)

/**
 * Optional interactive clarification flow embedded in a protocol JSON entry.
 * Supports CHOICE buttons (keys of [branches]) and SLIDER numeric ranges ([minValue]..[maxValue]).
 */
@Serializable
data class ClarificationFlow(
    val questionUk: String,
    val widgetType: String = "CHOICE",
    val sliderMin: Float? = null,
    val sliderMax: Float? = null,
    val sliderStep: Float? = null,
    val sliderInitial: Float? = null,
    val sliderUnitUk: String? = null,
    val sliderDecimals: Int = 0,
    val branches: Map<String, ClarificationBranch> = emptyMap()
) {
    fun toWidgetSpec(protocolId: String): ClarifyingWidgetSpec? {
        if (branches.isEmpty() || questionUk.isBlank()) return null
        return if (widgetType.equals("SLIDER", ignoreCase = true)) {
            val min = sliderMin ?: 1f
            val max = sliderMax ?: 10f
            val step = sliderStep ?: 1f
            val initial = sliderInitial ?: ((min + max) / 2f)
            ClarifyingWidgetSpec.ScaleSlider(
                contextId = protocolId,
                promptUk = questionUk,
                minValue = min,
                maxValue = max,
                stepSize = step,
                initialValue = initial,
                unitUk = sliderUnitUk ?: "/ 10",
                decimals = sliderDecimals
            )
        } else {
            ClarifyingWidgetSpec.ChoiceQuiz(
                contextId = protocolId,
                promptUk = questionUk,
                optionsUk = branches.keys.toList(),
                allowCustomInput = true
            )
        }
    }

    /**
     * Resolves a user's clarifying selection to a matching [ClarificationBranch]:
     * - For CHOICE flows: exact (case-insensitive) match against branch option keys.
     * - For SLIDER flows: extracts the numeric value (e.g. "39.2 °C", "7 / 10") and matches
     *   against the inclusive [minValue]..[maxValue] range (or parses a key range like "38.5-39.5").
     * Returns null when the user supplied custom free-text that does not match a branch key.
     */
    fun matchBranch(userAnswerUk: String): Pair<String, ClarificationBranch>? {
        val trimmed = userAnswerUk.trim()
        if (trimmed.isEmpty()) return null

        // 1. Direct option label match (case-insensitive)
        branches.entries.firstOrNull { (key, _) ->
            key.equals(trimmed, ignoreCase = true)
        }?.let { return it.key to it.value }

        // 2. Numeric slider range match
        if (widgetType.equals("SLIDER", ignoreCase = true)) {
            val numeric = extractLeadingFloat(trimmed)
            if (numeric != null) {
                branches.entries.firstOrNull { (key, branch) ->
                    val range = resolveNumericRange(key, branch)
                    range != null && numeric >= range.first - 0.001f && numeric <= range.second + 0.001f
                }?.let { return it.key to it.value }

                // Fallback to nearest numeric branch if slider value is slightly outside bounds
                val nearest = branches.entries.mapNotNull { entry ->
                    val range = resolveNumericRange(entry.key, entry.value) ?: return@mapNotNull null
                    val dist = when {
                        numeric < range.first -> range.first - numeric
                        numeric > range.second -> numeric - range.second
                        else -> 0f
                    }
                    entry to dist
                }.minByOrNull { it.second }
                if (nearest != null) {
                    return nearest.first.key to nearest.first.value
                }
            }
        }
        return null
    }

    private fun extractLeadingFloat(text: String): Float? {
        val match = NUMBER_REGEX.find(text.replace(',', '.')) ?: return null
        return match.value.toFloatOrNull()
    }

    private fun resolveNumericRange(key: String, branch: ClarificationBranch): Pair<Float, Float>? {
        if (branch.minValue != null && branch.maxValue != null) {
            return branch.minValue to branch.maxValue
        }
        val nums = NUMBER_REGEX.findAll(key.replace(',', '.'))
            .mapNotNull { it.value.toFloatOrNull() }
            .toList()
        return when {
            nums.size >= 2 -> minOf(nums[0], nums[1]) to maxOf(nums[0], nums[1])
            nums.size == 1 && (key.contains('<') || key.contains("до", ignoreCase = true)) ->
                Float.NEGATIVE_INFINITY to nums[0]
            nums.size == 1 && (key.contains('>') || key.contains('+') || key.contains("вище", ignoreCase = true)) ->
                nums[0] to Float.POSITIVE_INFINITY
            else -> null
        }
    }

    companion object {
        private val NUMBER_REGEX = Regex("\\d+(?:\\.\\d+)?")
    }
}

/**
 * Structured Ukrainian TCCC / emergency & urgent first-aid protocol entry stored offline in assets/rag.
 */
@Serializable
data class RagProtocolDocument(
    val id: String,
    val category: String = "COMBAT_TRAUMA",
    val marchStage: String,
    val titleUk: String,
    val keywordsUk: List<String>,
    val summaryUk: String,
    val stepsUk: List<String>,
    val contraindicationsUk: String,
    val recommendedWidget: String = "NONE",
    val clarificationFlow: ClarificationFlow? = null
) {
    fun resolvedCategory(): ProtocolCategory =
        runCatching { ProtocolCategory.valueOf(category) }.getOrDefault(ProtocolCategory.COMBAT_TRAUMA)

    fun isTraumaProtocol(): Boolean = resolvedCategory() == ProtocolCategory.COMBAT_TRAUMA

    fun resolvedMarchStage(): MarchStage =
        runCatching { MarchStage.valueOf(marchStage) }.getOrDefault(MarchStage.CIRCULATION)

    fun resolvedWidget(): RecommendedWidget =
        runCatching { RecommendedWidget.valueOf(recommendedWidget) }.getOrDefault(RecommendedWidget.NONE)

    /**
     * Renders a clean, calm, natural Ukrainian clinical response without technical jargon.
     */
    fun formatUkrainianProtocol(): String = buildString {
        append(titleUk)
        append("\n\n")
        append(summaryUk)
        append("\n\nЩо робити зараз:\n")
        stepsUk.forEach { step ->
            append(step)
            append("\n")
        }
        if (contraindicationsUk.isNotBlank()) {
            append("\nВажливо: ")
            append(contraindicationsUk)
        }
    }.trim()

    /**
     * Renders a tailored Ukrainian response for a matched [ClarificationBranch].
     */
    fun formatClarificationBranch(selectedLabelUk: String, branch: ClarificationBranch): String = buildString {
        append(titleUk)
        append(" — ")
        append(selectedLabelUk)
        if (!branch.urgencyWarningUk.isNullOrBlank()) {
            append("\n\nУВАГА: ")
            append(branch.urgencyWarningUk.trim())
        }
        append("\n\nПлан дій:\n")
        branch.stepsUk.forEach { step ->
            append(step)
            append("\n")
        }
        if (contraindicationsUk.isNotBlank()) {
            append("\nВажливо: ")
            append(contraindicationsUk)
        }
    }.trim()
}

/**
 * Offline loader for the Ukrainian medical RAG knowledge base.
 */
object RagKnowledgeLoader {
    private const val ASSET_PATH = "rag/tccc_knowledge_uk.json"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun loadFromAssets(context: Context): List<RagProtocolDocument> {
        val raw = context.assets.open(ASSET_PATH).bufferedReader(Charsets.UTF_8).use { it.readText() }
        return parseJson(raw)
    }

    fun parseJson(rawJson: String): List<RagProtocolDocument> {
        return json.decodeFromString<List<RagProtocolDocument>>(rawJson)
    }
}
