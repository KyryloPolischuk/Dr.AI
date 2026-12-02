package com.tacmed.ai.domain.ai

/**
 * Interactive clarifying widgets rendered dynamically inside Dr. AI response cards
 * instead of plain-text follow-up questions.
 */
sealed interface ClarifyingWidgetSpec {
    val contextId: String
    val promptUk: String

    /**
     * Selectable tactical option buttons plus an optional "Інший варіант" inline text input.
     */
    data class ChoiceQuiz(
        override val contextId: String,
        override val promptUk: String,
        val optionsUk: List<String>,
        val allowCustomInput: Boolean = true,
        val customInputHintUk: String = "Опишіть ваш варіант…"
    ) : ClarifyingWidgetSpec

    /**
     * Numeric scale slider (e.g., body temperature 36.0–41.0 °C or pain intensity 1–10)
     * with live readout and a "Підтвердити" button.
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

/**
 * Tailored clinical response generated after the user interacts with a clarifying widget.
 */
data class ClarificationResolution(
    val responseUk: String,
    val followUpWidget: ClarifyingWidgetSpec? = null,
    val activateMarchTriage: Boolean = false,
    val showMedicationSafety: Boolean = false,
    val updatedPainScore: Int? = null
)
