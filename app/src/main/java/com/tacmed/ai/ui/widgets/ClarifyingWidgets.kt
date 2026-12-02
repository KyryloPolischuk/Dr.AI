package com.tacmed.ai.ui.widgets

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.tacmed.ai.domain.ai.ClarifyingWidgetSpec
import com.tacmed.ai.ui.components.InlineWidgetSurface
import com.tacmed.ai.ui.components.TacticalStatusPill
import com.tacmed.ai.ui.theme.LocalTacticalColors
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Renders a dynamic interactive clarifying widget ([ClarifyingWidgetSpec.ChoiceQuiz] or
 * [ClarifyingWidgetSpec.ScaleSlider]) directly inside a Dr. AI response card.
 */
@Composable
fun InlineClarifyingWidget(
    spec: ClarifyingWidgetSpec,
    answeredSummaryUk: String?,
    onChoiceSelected: (contextId: String, selectionUk: String) -> Unit,
    onSliderConfirmed: (contextId: String, value: Float, formattedLabelUk: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val tactical = LocalTacticalColors.current

    if (!answeredSummaryUk.isNullOrBlank()) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = tactical.safeGreenContainer,
            border = BorderStroke(1.dp, tactical.safeGreen.copy(alpha = 0.5f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = tactical.safeGreen,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = answeredSummaryUk,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
        return
    }

    when (spec) {
        is ClarifyingWidgetSpec.ChoiceQuiz -> InlineChoiceQuizWidget(
            spec = spec,
            onSelect = { selection -> onChoiceSelected(spec.contextId, selection) },
            modifier = modifier
        )

        is ClarifyingWidgetSpec.ScaleSlider -> InlineScaleSliderWidget(
            spec = spec,
            onConfirm = { value, label -> onSliderConfirmed(spec.contextId, value, label) },
            modifier = modifier
        )
    }
}

@Composable
private fun InlineChoiceQuizWidget(
    spec: ClarifyingWidgetSpec.ChoiceQuiz,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val tactical = LocalTacticalColors.current
    var showCustomInput by remember(spec.contextId) { mutableStateOf(false) }
    var customText by remember(spec.contextId) { mutableStateOf("") }

    InlineWidgetSurface(
        modifier = modifier,
        accentBorderColor = tactical.criticalAccent.copy(alpha = 0.55f)
    ) {
        Text(
            text = spec.promptUk,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )

        Spacer(modifier = Modifier.height(10.dp))

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            spec.optionsUk.forEach { optionUk ->
                Surface(
                    onClick = { onSelect(optionUk) },
                    shape = RoundedCornerShape(14.dp),
                    color = tactical.cardSurface,
                    border = BorderStroke(1.dp, tactical.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = optionUk,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = tactical.criticalAccent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (spec.allowCustomInput) {
                OutlinedButton(
                    onClick = { showCustomInput = !showCustomInput },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, tactical.khakiAccent.copy(alpha = 0.7f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = null,
                        tint = tactical.khakiAccent,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Інший варіант",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                AnimatedVisibility(visible = showCustomInput) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = customText,
                            onValueChange = { customText = it },
                            placeholder = { Text(spec.customInputHintUk, style = MaterialTheme.typography.bodySmall) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(
                                onSend = {
                                    val trimmed = customText.trim()
                                    if (trimmed.isNotEmpty()) onSelect(trimmed)
                                }
                            ),
                            modifier = Modifier.weight(1f)
                        )

                        IconButton(
                            onClick = {
                                val trimmed = customText.trim()
                                if (trimmed.isNotEmpty()) onSelect(trimmed)
                            },
                            enabled = customText.isNotBlank()
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = "Підтвердити",
                                tint = if (customText.isNotBlank()) tactical.criticalAccent else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InlineScaleSliderWidget(
    spec: ClarifyingWidgetSpec.ScaleSlider,
    onConfirm: (Float, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val tactical = LocalTacticalColors.current
    var currentValue by remember(spec.contextId) { mutableFloatStateOf(spec.initialValue) }

    val snappedValue = if (spec.stepSize > 0f) {
        val stepsFromMin = ((currentValue - spec.minValue) / spec.stepSize).roundToInt()
        (spec.minValue + stepsFromMin * spec.stepSize).coerceIn(spec.minValue, spec.maxValue)
    } else {
        currentValue
    }

    val formattedValue = if (spec.decimals > 0) {
        String.format(Locale.US, "%.${spec.decimals}f %s", snappedValue, spec.unitUk)
    } else {
        "${snappedValue.roundToInt()} ${spec.unitUk}"
    }

    val normalizedProgress = ((snappedValue - spec.minValue) / (spec.maxValue - spec.minValue)).coerceIn(0f, 1f)
    val accentColor = when {
        normalizedProgress >= 0.72f -> tactical.dangerCrimson
        normalizedProgress >= 0.45f -> tactical.warningAmber
        else -> tactical.criticalAccent
    }

    InlineWidgetSurface(
        modifier = modifier,
        accentBorderColor = accentColor.copy(alpha = 0.6f)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = spec.promptUk,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            TacticalStatusPill(
                text = formattedValue,
                containerColor = accentColor.copy(alpha = 0.18f),
                contentColor = accentColor
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        Slider(
            value = currentValue,
            onValueChange = { currentValue = it },
            valueRange = spec.minValue..spec.maxValue,
            colors = SliderDefaults.colors(
                thumbColor = accentColor,
                activeTrackColor = accentColor,
                inactiveTrackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
            )
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val minLabel = if (spec.decimals > 0) {
                String.format(Locale.US, "%.${spec.decimals}f %s", spec.minValue, spec.unitUk)
            } else {
                "${spec.minValue.roundToInt()}"
            }
            val maxLabel = if (spec.decimals > 0) {
                String.format(Locale.US, "%.${spec.decimals}f %s", spec.maxValue, spec.unitUk)
            } else {
                "${spec.maxValue.roundToInt()}"
            }
            Text(
                text = minLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = maxLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Button(
            onClick = { onConfirm(snappedValue, formattedValue) },
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = tactical.criticalAccent,
                contentColor = tactical.onCriticalAccent
            )
        ) {
            Text(
                text = "Підтвердити ($formattedValue)",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
