package com.tacmed.ai.domain.ai

/**
 * Single conversational turn passed to the on-device LLM so it maintains full dialogue context
 * across follow-up messages and clarifying widget answers.
 */
data class ConversationTurn(
    val isUser: Boolean,
    val textUk: String
)

/**
 * Dynamic clarifying widgets generated universally by the on-device LLM via [LlmWidgetTagParser]
 * and rendered inside Dr. AI response cards.
 */
sealed interface ClarifyingWidgetSpec {
    val contextId: String
    val promptUk: String

    /**
     * Selectable option buttons plus an optional "Інший варіант" inline custom text input.
     */
    data class ChoiceQuiz(
        override val contextId: String,
        override val promptUk: String,
        val optionsUk: List<String>,
        val allowCustomInput: Boolean = true,
        val customInputHintUk: String = "Опишіть ваш варіант…"
    ) : ClarifyingWidgetSpec

    /**
     * Numeric scale slider (e.g., 36.0–41.0 °C or 1–10) with live readout and a "Підтвердити" button.
     */
    data class ScaleSlider(
        override val contextId: String,
        override val promptUk: String,
        val minValue: Float,
        val maxValue: Float,
        val stepSize: Float,
        val initialValue: Float,
        val unitUk: String,
        val decimals: Int = 0
    ) : ClarifyingWidgetSpec
}
