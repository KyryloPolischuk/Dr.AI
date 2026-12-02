package com.tacmed.ai.ui.widgets

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tacmed.ai.domain.safety.CasualtyClinicalState
import com.tacmed.ai.domain.safety.GatekeeperProtocolVerdict
import com.tacmed.ai.domain.safety.MarchEvent
import com.tacmed.ai.domain.safety.MarchStage
import com.tacmed.ai.domain.safety.MarchStagePrompt
import com.tacmed.ai.domain.safety.MedicationDecision
import com.tacmed.ai.domain.safety.MedicationEvaluation
import com.tacmed.ai.ui.components.InlineWidgetSurface
import com.tacmed.ai.ui.components.TacticalStatusPill
import com.tacmed.ai.ui.theme.LocalTacticalColors
import kotlin.math.roundToInt

/**
 * Dynamic inline M.A.R.C.H. binary assessment block embedded inside Dr. AI response cards
 * whenever triage evaluation is triggered. Feeds answers directly back into [MarchStateMachine].
 */
@Composable
fun InlineMarchTriageWidget(
    clinicalState: CasualtyClinicalState,
    stagePrompt: MarchStagePrompt,
    onEvent: (MarchEvent) -> Unit,
    modifier: Modifier = Modifier
) {
    val tactical = LocalTacticalColors.current

    InlineWidgetSurface(
        modifier = modifier,
        accentBorderColor = if (stagePrompt.isCriticalAlert) {
            tactical.dangerCrimson.copy(alpha = 0.8f)
        } else {
            tactical.criticalAccent.copy(alpha = 0.65f)
        }
    ) {
        // Full-width M A R C H P E stage pill strip — fits all 7 letters evenly with zero clipping
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            MarchStage.entries.forEach { stage ->
                val isCurrent = stage == clinicalState.currentStage
                val isCompleted = stage in clinicalState.completedStages
                val bg = when {
                    isCurrent -> tactical.criticalAccent
                    isCompleted -> tactical.safeGreenContainer
                    else -> tactical.cardSurface
                }
                val fg = when {
                    isCurrent -> tactical.onCriticalAccent
                    isCompleted -> tactical.safeGreen
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Surface(
                    onClick = {
                        onEvent(MarchEvent.NavigateToStage(stage, forceOverride = false))
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    color = bg,
                    border = BorderStroke(1.dp, if (isCurrent) tactical.criticalAccent else tactical.cardBorder)
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stage.code,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = fg,
                            maxLines = 1,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        TacticalStatusPill(
            text = "M.A.R.C.H. • ${stagePrompt.stage.code}: ${stagePrompt.stage.titleUk}",
            containerColor = if (stagePrompt.isCriticalAlert) {
                tactical.dangerCrimsonContainer
            } else {
                MaterialTheme.colorScheme.primaryContainer
            },
            contentColor = if (stagePrompt.isCriticalAlert) {
                tactical.dangerCrimson
            } else {
                MaterialTheme.colorScheme.onPrimaryContainer
            }
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = stagePrompt.questionUk,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = stagePrompt.directiveUk,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (stagePrompt.blockingReasonUk != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Warning,
                    contentDescription = null,
                    tint = tactical.dangerCrimson,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stagePrompt.blockingReasonUk,
                    style = MaterialTheme.typography.labelSmall,
                    color = tactical.dangerCrimson
                )
            }
        }

        // Immediate actionable feedback banner on every tap (eliminates silent / dead clicks)
        AnimatedVisibility(visible = !clinicalState.activeFeedbackUk.isNullOrBlank()) {
            val feedbackText = clinicalState.activeFeedbackUk.orEmpty()
            val isUrgentFeedback = feedbackText.startsWith("🚨") || feedbackText.startsWith("⛔")
            val isWarnFeedback = feedbackText.startsWith("⚠️")
            val accent = when {
                isUrgentFeedback -> tactical.dangerCrimson
                isWarnFeedback -> tactical.warningAmber
                else -> tactical.safeGreen
            }
            val bg = when {
                isUrgentFeedback -> tactical.dangerCrimsonContainer
                isWarnFeedback -> tactical.warningAmberContainer
                else -> tactical.safeGreenContainer
            }
            Column {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = bg,
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = feedbackText,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Glove-friendly binary buttons with concise non-truncating labels
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { onEvent(MarchEvent.AnswerBinary(answerYes = true)) },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = tactical.criticalAccent,
                    contentColor = tactical.onCriticalAccent
                )
            ) {
                Text(
                    text = stagePrompt.yesLabelUk,
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp),
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    textAlign = TextAlign.Center
                )
            }

            OutlinedButton(
                onClick = { onEvent(MarchEvent.AnswerBinary(answerYes = false)) },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                border = BorderStroke(1.2.dp, tactical.khakiAccent)
            ) {
                Text(
                    text = stagePrompt.noLabelUk,
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

/**
 * Dynamic inline 1–10 Pain Slider + live MedicationSafetyGatekeeper verdict card
 * embedded inside Dr. AI response cards when pain or medication evaluation is active.
 */
@Composable
fun InlinePainAndMedicationWidget(
    painScore: Int,
    verdict: GatekeeperProtocolVerdict,
    onPainScoreChanged: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val tactical = LocalTacticalColors.current
    val clampedPain = painScore.coerceIn(1, 10)
    val (painLabelUk, painColor) = when (clampedPain) {
        in 1..3 -> "Слабкий" to tactical.safeGreen
        in 4..6 -> "Помірний" to tactical.warningAmber
        in 7..8 -> "Сильний" to tactical.warningOrange
        else -> "Нестерпний" to tactical.dangerCrimson
    }

    InlineWidgetSurface(
        modifier = modifier,
        accentBorderColor = if (verdict.hasHardBlock) {
            tactical.dangerCrimson.copy(alpha = 0.65f)
        } else {
            tactical.safeGreen.copy(alpha = 0.65f)
        }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Шкала болю (1–10)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            TacticalStatusPill(
                text = "$clampedPain / 10 • $painLabelUk",
                containerColor = painColor.copy(alpha = 0.18f),
                contentColor = painColor
            )
        }

        Slider(
            value = clampedPain.toFloat(),
            onValueChange = { onPainScoreChanged(it.roundToInt().coerceIn(1, 10)) },
            valueRange = 1f..10f,
            steps = 8,
            colors = SliderDefaults.colors(
                thumbColor = painColor,
                activeTrackColor = painColor,
                inactiveTrackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
            )
        )

        Spacer(modifier = Modifier.height(6.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.VerifiedUser,
                contentDescription = null,
                tint = if (verdict.hasHardBlock) tactical.dangerCrimson else tactical.safeGreen,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "Шлюз безпеки ліків (CWMP / IFAK)",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        CompactMedicationRow(evaluation = verdict.nonSelectiveNsaids)
        Spacer(modifier = Modifier.height(6.dp))
        CompactMedicationRow(evaluation = verdict.cwmpParacetamol)
        Spacer(modifier = Modifier.height(6.dp))
        CompactMedicationRow(evaluation = verdict.cwmpMeloxicam)
    }
}

@Composable
private fun CompactMedicationRow(evaluation: MedicationEvaluation) {
    val tactical = LocalTacticalColors.current
    val permitted = evaluation.decision == MedicationDecision.PERMITTED
    val accent: Color = if (permitted) tactical.safeGreen else tactical.dangerCrimson
    val bg: Color = if (permitted) tactical.safeGreenContainer else tactical.dangerCrimsonContainer

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bg,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (permitted) Icons.Rounded.CheckCircle else Icons.Rounded.Block,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = evaluation.medicationNameUk,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                TacticalStatusPill(
                    text = if (permitted) "ДОЗВОЛЕНО" else "ЗАБЛОКОВАНО",
                    containerColor = accent.copy(alpha = 0.2f),
                    contentColor = accent
                )
            }
            if (evaluation.dosageUk != null) {
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = evaluation.dosageUk,
                    style = MaterialTheme.typography.labelSmall,
                    color = accent
                )
            }
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = evaluation.explanationUk,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Inline action button at the end of a triage card saving DD Form 1380 directly to Room
 * so it appears immediately in the "Збережені" tab.
 */
@Composable
fun InlineSaveCasualtyCardAction(
    isSaved: Boolean,
    onSaveClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tactical = LocalTacticalColors.current

    if (isSaved) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = tactical.safeGreenContainer,
            border = BorderStroke(1.dp, tactical.safeGreen.copy(alpha = 0.55f))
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
                    text = "Картку DD Form 1380 збережено у вкладці «Збережені»",
                    style = MaterialTheme.typography.labelMedium,
                    color = tactical.safeGreen
                )
            }
        }
    } else {
        OutlinedButton(
            onClick = onSaveClick,
            modifier = modifier
                .fillMaxWidth()
                .height(46.dp),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, tactical.khakiAccent.copy(alpha = 0.75f))
        ) {
            Icon(
                imageVector = Icons.Rounded.BookmarkAdd,
                contentDescription = null,
                tint = tactical.khakiAccent,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Зберегти картку пораненого (DD Form 1380)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
