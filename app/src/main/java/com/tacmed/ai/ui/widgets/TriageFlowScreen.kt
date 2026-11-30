package com.tacmed.ai.ui.widgets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tacmed.ai.domain.safety.CasualtyClinicalState
import com.tacmed.ai.domain.safety.GatekeeperProtocolVerdict
import com.tacmed.ai.domain.safety.MarchEvent
import com.tacmed.ai.domain.safety.MarchStage
import com.tacmed.ai.domain.safety.MarchStagePrompt
import com.tacmed.ai.domain.safety.MedicationDecision
import com.tacmed.ai.domain.safety.MedicationEvaluation
import com.tacmed.ai.domain.safety.RecommendedWidget
import com.tacmed.ai.ui.components.TacticalGlassCard
import com.tacmed.ai.ui.components.TacticalStatusPill
import com.tacmed.ai.ui.theme.LocalTacticalColors
import kotlin.math.roundToInt

/**
 * Interactive M.A.R.C.H. Finite State Machine triage flow with glove-friendly binary (Так/Ні)
 * decision buttons, 1–10 Pain Slider, live MedicationSafetyGatekeeper verdict card,
 * and one-tap DD Form 1380 Casualty Card persistence.
 */
@Composable
fun TriageFlowScreen(
    clinicalState: CasualtyClinicalState,
    stagePrompt: MarchStagePrompt,
    gatekeeperVerdict: GatekeeperProtocolVerdict,
    onEvent: (MarchEvent) -> Unit,
    onSaveCasualtyCard: () -> Unit,
    onOpenWidgetTab: (RecommendedWidget) -> Unit,
    lastSavedCardBannerUk: String? = null,
    modifier: Modifier = Modifier
) {
    val tactical = LocalTacticalColors.current

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. M.A.R.C.H. Stage Stepper Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MarchStage.entries.forEach { stage ->
                val isCurrent = stage == clinicalState.currentStage
                val isCompleted = stage in clinicalState.completedStages
                val bgColor = when {
                    isCurrent -> tactical.criticalAccent
                    isCompleted -> tactical.safeGreenContainer
                    else -> tactical.glassSurface
                }
                val fgColor = when {
                    isCurrent -> tactical.onCriticalAccent
                    isCompleted -> tactical.safeGreen
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Surface(
                    onClick = {
                        onEvent(MarchEvent.NavigateToStage(stage, forceOverride = false))
                    },
                    shape = RoundedCornerShape(14.dp),
                    color = bgColor,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (isCurrent) tactical.criticalAccent else tactical.glassBorder
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isCompleted && !isCurrent) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = fgColor,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                        Text(
                            text = "${stage.code} • ${stage.titleUk}",
                            style = MaterialTheme.typography.labelMedium,
                            color = fgColor
                        )
                    }
                }
            }
        }

        // 2. Active Deterministic M.A.R.C.H. Question & Binary Controls
        TacticalGlassCard(
            accentBorderColor = if (stagePrompt.isCriticalAlert) tactical.dangerCrimson else tactical.criticalAccent
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TacticalStatusPill(
                    text = "ЕТАП ${stagePrompt.stage.code} • ${stagePrompt.stage.titleUk.uppercase()}",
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
                TextButton(onClick = { onEvent(MarchEvent.Reset) }) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(text = "Скинути", style = MaterialTheme.typography.labelMedium)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = stagePrompt.questionUk,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = stagePrompt.directiveUk,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (stagePrompt.blockingReasonUk != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = tactical.dangerCrimsonContainer,
                    border = BorderStroke(1.dp, tactical.dangerCrimson.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = tactical.dangerCrimson,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stagePrompt.blockingReasonUk,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Binary (Так / Ні) Glove-Friendly Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { onEvent(MarchEvent.AnswerBinary(answerYes = true)) },
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tactical.criticalAccent,
                        contentColor = tactical.onCriticalAccent
                    )
                ) {
                    Text(
                        text = stagePrompt.yesLabelUk,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedButton(
                    onClick = { onEvent(MarchEvent.AnswerBinary(answerYes = false)) },
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.5.dp, tactical.khakiAccent)
                ) {
                    Text(
                        text = stagePrompt.noLabelUk,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // Quick launch shortcut for recommended interactive widget (Tourniquet or CPR)
            if (stagePrompt.recommendedWidget == RecommendedWidget.TOURNIQUET_TIMER ||
                stagePrompt.recommendedWidget == RecommendedWidget.CPR_METRONOME
            ) {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { onOpenWidgetTab(stagePrompt.recommendedWidget) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, tactical.dangerCrimson)
                ) {
                    Text(
                        text = if (stagePrompt.recommendedWidget == RecommendedWidget.TOURNIQUET_TIMER) {
                            "Відкрити таймер турнікета (60/90/120 хв)"
                        } else {
                            "Відкрити метроном СЛР (110 уд/хв • 30:2)"
                        },
                        color = tactical.dangerCrimson
                    )
                }
            }
        }

        // 3. Interactive 1–10 Pain Slider Card
        PainScaleSliderCard(
            painScore = clinicalState.painScore.coerceIn(1, 10),
            onPainChange = { score -> onEvent(MarchEvent.UpdatePainScore(score)) }
        )

        // 4. Deterministic MedicationSafetyGatekeeper Live Verdict Card
        MedicationSafetyVerdictCard(verdict = gatekeeperVerdict)

        // 5. Save DD Form 1380 Casualty Card Action
        TacticalGlassCard(
            accentBorderColor = tactical.khakiAccent.copy(alpha = 0.6f)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Rounded.Description,
                    contentDescription = null,
                    tint = tactical.khakiAccent
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Картка пораненого (DD Form 1380)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "AVPU: ${clinicalState.deriveAvpuLevel()} • Біль: ${clinicalState.painScore}/10 • Втручань: ${clinicalState.interventionsLog.size}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (lastSavedCardBannerUk != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = lastSavedCardBannerUk,
                    style = MaterialTheme.typography.bodySmall,
                    color = tactical.safeGreen
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Button(
                onClick = onSaveCasualtyCard,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary
                )
            ) {
                Icon(imageVector = Icons.Rounded.HealthAndSafety, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = "Зберегти картку DD Form 1380 у Room")
            }
        }
    }
}

@Composable
private fun PainScaleSliderCard(
    painScore: Int,
    onPainChange: (Int) -> Unit
) {
    val tactical = LocalTacticalColors.current
    val (labelUk, badgeColor) = when (painScore) {
        in 1..3 -> "Слабкий біль" to tactical.safeGreen
        in 4..6 -> "Помірний біль" to tactical.warningAmber
        in 7..8 -> "Сильний біль" to tactical.warningOrange
        else -> "Нестерпний біль" to tactical.dangerCrimson
    }

    TacticalGlassCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Шкала болю (1–10)",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            TacticalStatusPill(
                text = "$painScore / 10 • $labelUk",
                containerColor = badgeColor.copy(alpha = 0.18f),
                contentColor = badgeColor
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Slider(
            value = painScore.toFloat(),
            onValueChange = { onPainChange(it.roundToInt().coerceIn(1, 10)) },
            valueRange = 1f..10f,
            steps = 8,
            colors = SliderDefaults.colors(
                thumbColor = badgeColor,
                activeTrackColor = badgeColor,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = "1 (мінімальний)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(text = "5 (помірний)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(text = "10 (максимальний)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MedicationSafetyVerdictCard(
    verdict: GatekeeperProtocolVerdict
) {
    val tactical = LocalTacticalColors.current

    TacticalGlassCard(
        accentBorderColor = if (verdict.hasHardBlock) tactical.dangerCrimson.copy(alpha = 0.7f) else tactical.safeGreen
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.VerifiedUser,
                contentDescription = null,
                tint = if (verdict.hasHardBlock) tactical.dangerCrimson else tactical.safeGreen
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Фармакологічний шлюз безпеки",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        MedicationEvaluationRow(evaluation = verdict.nonSelectiveNsaids)
        Spacer(modifier = Modifier.height(8.dp))
        MedicationEvaluationRow(evaluation = verdict.cwmpParacetamol)
        Spacer(modifier = Modifier.height(8.dp))
        MedicationEvaluationRow(evaluation = verdict.cwmpMeloxicam)
    }
}

@Composable
private fun MedicationEvaluationRow(evaluation: MedicationEvaluation) {
    val tactical = LocalTacticalColors.current
    val permitted = evaluation.decision == MedicationDecision.PERMITTED
    val accent: Color = if (permitted) tactical.safeGreen else tactical.dangerCrimson
    val bg: Color = if (permitted) tactical.safeGreenContainer else tactical.dangerCrimsonContainer

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bg,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (permitted) Icons.Rounded.CheckCircle else Icons.Rounded.Block,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = evaluation.medicationNameUk,
                        style = MaterialTheme.typography.labelLarge,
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
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Дозування: ${evaluation.dosageUk}",
                    style = MaterialTheme.typography.labelMedium,
                    color = accent
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = evaluation.explanationUk,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
