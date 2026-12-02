package com.tacmed.ai.domain.ai

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Result of parsing an LLM response for structured trailing widget tags.
 */
data class ParsedLlmOutput(
    val cleanTextUk: String,
    val widget: ClarifyingWidgetSpec?
)

/**
 * Universal, symptom-agnostic parser for structured clarifying widget directives emitted by the on-device LLM:
 *
 * Choice widget format:
 *   [WIDGET_TITLE]: <short Ukrainian question>
 *   [WIDGET_OPTIONS]: <Option 1> | <Option 2> | <Option 3> | <Option 4>
 *
 * Slider widget format:
 *   [WIDGET_SLIDER]: <label> | <min> | <max> | <unit>
 *
 * Strips all raw [WIDGET_*] directives cleanly from the displayed text.
 * If no valid widget directive is present, [ParsedLlmOutput.widget] is null.
 */
object LlmWidgetTagParser {

    private val TITLE_LINE_REGEX = Regex(
        pattern = "(?im)^\\s*(?:\\*\\*)?\\[WIDGET_TITLE](?:\\*\\*)?\\s*:?\\s*(.+?)\\s*$"
    )
    private val OPTIONS_LINE_REGEX = Regex(
        pattern = "(?im)^\\s*(?:\\*\\*)?\\[WIDGET_OPTIONS](?:\\*\\*)?\\s*:?\\s*(.+?)\\s*$"
    )
    private val SLIDER_LINE_REGEX = Regex(
        pattern = "(?im)^\\s*(?:\\*\\*)?\\[WIDGET_SLIDER](?:\\*\\*)?\\s*:?\\s*(.+?)\\s*$"
    )
    private val ANY_WIDGET_LINE_REGEX = Regex(
        pattern = "(?im)^\\s*(?:\\*\\*)?\\[WIDGET_(?:TITLE|OPTIONS|SLIDER)](?:\\*\\*)?.*$"
    )
    private val PARTIAL_TAG_START_REGEX = Regex(
        pattern = "(?i)(?:\\r?\\n)?\\s*(?:\\*\\*)?\\[WIDGET_[A-Z_]*.*$",
        option = RegexOption.DOT_MATCHES_ALL
    )

    /**
     * Hides complete and partial trailing `[WIDGET_...` directives while tokens are actively streaming
     * so raw protocol tags never flicker in the chat bubble.
     */
    fun stripForStreaming(rawText: String): String {
        if (!rawText.contains("[WIDGET_", ignoreCase = true)) return rawText
        return PARTIAL_TAG_START_REGEX.replace(rawText, "").trimEnd()
    }

    /**
     * Parses structured `[WIDGET_*]` blocks from a completed LLM response and strips them from the text.
     */
    fun parse(rawText: String, widgetContextId: String = "llm_widget"): ParsedLlmOutput {
        if (!rawText.contains("[WIDGET_", ignoreCase = true)) {
            return ParsedLlmOutput(cleanTextUk = rawText.trim(), widget = null)
        }

        val titleMatch = TITLE_LINE_REGEX.find(rawText)?.groupValues?.getOrNull(1)?.trim()
        val optionsRaw = OPTIONS_LINE_REGEX.find(rawText)?.groupValues?.getOrNull(1)?.trim()
        val sliderRaw = SLIDER_LINE_REGEX.find(rawText)?.groupValues?.getOrNull(1)?.trim()

        val widget: ClarifyingWidgetSpec? = when {
            !sliderRaw.isNullOrBlank() -> parseSlider(
                rawSpec = sliderRaw,
                fallbackTitle = titleMatch,
                contextId = widgetContextId
            )

            !optionsRaw.isNullOrBlank() -> parseChoiceQuiz(
                rawOptions = optionsRaw,
                title = titleMatch,
                contextId = widgetContextId
            )

            else -> null
        }

        val cleanedText = ANY_WIDGET_LINE_REGEX
            .replace(rawText, "")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()

        return ParsedLlmOutput(
            cleanTextUk = cleanedText,
            widget = widget
        )
    }

    private fun parseChoiceQuiz(
        rawOptions: String,
        title: String?,
        contextId: String
    ): ClarifyingWidgetSpec.ChoiceQuiz? {
        val options = rawOptions.split('|')
            .map { it.trim().trim('"', '«', '»', '•', '-') }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(5)

        if (options.size < 2) return null

        val resolvedTitle = title?.takeIf { it.isNotBlank() } ?: "Уточніть деталі:"
        return ClarifyingWidgetSpec.ChoiceQuiz(
            contextId = contextId,
            promptUk = resolvedTitle,
            optionsUk = options,
            allowCustomInput = true
        )
    }

    private fun parseSlider(
        rawSpec: String,
        fallbackTitle: String?,
        contextId: String
    ): ClarifyingWidgetSpec.ScaleSlider? {
        val parts = rawSpec.split('|').map { it.trim() }
        if (parts.size < 3) return null

        val label = parts[0].ifBlank { fallbackTitle ?: "Оцініть показник:" }
        val minVal = parseLocalizedFloat(parts[1]) ?: return null
        val maxVal = parseLocalizedFloat(parts[2]) ?: return null
        if (maxVal <= minVal) return null

        val unit = parts.getOrNull(3)?.takeIf { it.isNotBlank() } ?: ""
        val span = maxVal - minVal
        val hasDecimalInput = parts[1].contains('.') || parts[1].contains(',') ||
            parts[2].contains('.') || parts[2].contains(',')
        val useTenths = (span <= 10f && (hasDecimalInput || unit.contains("°", ignoreCase = true)))

        val stepSize = if (useTenths) 0.1f else 1f
        val decimals = if (useTenths) 1 else 0
        val rawMidpoint = (minVal + maxVal) / 2f
        val snappedMidpoint = if (useTenths) {
            (rawMidpoint * 10f).roundToInt() / 10f
        } else {
            rawMidpoint.roundToInt().toFloat()
        }.coerceIn(minVal, maxVal)

        // Guard against degenerate zero-step sliders
        if (abs(maxVal - minVal) < stepSize) return null

        return ClarifyingWidgetSpec.ScaleSlider(
            contextId = contextId,
            promptUk = label,
            minValue = minVal,
            maxValue = maxVal,
            stepSize = stepSize,
            initialValue = snappedMidpoint,
            unitUk = unit,
            decimals = decimals
        )
    }

    private fun parseLocalizedFloat(token: String): Float? {
        val cleaned = token.replace(',', '.').replace(Regex("[^0-9.\\-]"), "")
        return cleaned.toFloatOrNull()
    }
}
