package com.tacmed.ai.ui.widgets

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.tacmed.ai.ui.components.InlineWidgetSurface
import com.tacmed.ai.ui.components.TacticalStatusPill
import com.tacmed.ai.ui.theme.LocalTacticalColors
import kotlinx.coroutines.delay

private const val CPR_BPM = 110
private const val BEAT_INTERVAL_MS = 545L // 60,000 / 110 ≈ 545 ms
private const val COMPRESSIONS_PER_CYCLE = 30
private const val BREATH_BEATS_PER_CYCLE = 2

private enum class CprPhase {
    COMPRESSIONS,
    BREATHS
}

/**
 * Dynamic inline 110 BPM CPR Metronome embedded inside Dr. AI response cards
 * whenever cardiac arrest / no pulse / not breathing is detected.
 */
@Composable
fun CprMetronomeWidget(
    modifier: Modifier = Modifier,
    initialCyclesCompleted: Int = 0,
    onCyclesChanged: (Int) -> Unit = {}
) {
    val context = LocalContext.current
    val tactical = LocalTacticalColors.current

    var isRunning by remember { mutableStateOf(false) }
    var hapticEnabled by remember { mutableStateOf(true) }
    var phase by remember { mutableStateOf(CprPhase.COMPRESSIONS) }
    var compressionCount by remember { mutableIntStateOf(0) }
    var breathCount by remember { mutableIntStateOf(0) }
    var completedCycles by remember { mutableIntStateOf(initialCyclesCompleted) }
    var beatPulseActive by remember { mutableStateOf(false) }

    LaunchedEffect(isRunning, hapticEnabled) {
        if (!isRunning) {
            beatPulseActive = false
            return@LaunchedEffect
        }
        while (isRunning) {
            beatPulseActive = true
            val isBreathPhase = phase == CprPhase.BREATHS
            if (hapticEnabled) {
                triggerCprHapticPulse(
                    context = context,
                    durationMs = if (isBreathPhase) 120L else 48L,
                    amplitude = if (isBreathPhase) 255 else 210
                )
            }

            if (phase == CprPhase.COMPRESSIONS) {
                compressionCount += 1
                if (compressionCount >= COMPRESSIONS_PER_CYCLE) {
                    phase = CprPhase.BREATHS
                    breathCount = 0
                }
            } else {
                breathCount += 1
                if (breathCount >= BREATH_BEATS_PER_CYCLE) {
                    completedCycles += 1
                    onCyclesChanged(completedCycles)
                    phase = CprPhase.COMPRESSIONS
                    compressionCount = 0
                    breathCount = 0
                }
            }

            delay(150L)
            beatPulseActive = false
            val remainingMs = if (phase == CprPhase.BREATHS) 850L else (BEAT_INTERVAL_MS - 150L)
            delay(remainingMs)
        }
    }

    val pulseScale by animateFloatAsState(
        targetValue = if (beatPulseActive) 1.12f else 1.0f,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
        label = "cpr_pulse_scale"
    )
    val accentColor by animateColorAsState(
        targetValue = when {
            !isRunning -> tactical.brandCrimson
            phase == CprPhase.BREATHS -> tactical.warningAmber
            else -> tactical.dangerCrimson
        },
        label = "cpr_accent_color"
    )

    InlineWidgetSurface(
        modifier = modifier,
        accentBorderColor = accentColor.copy(alpha = if (isRunning) 0.9f else 0.45f)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Метроном СЛР • $CPR_BPM уд/хв",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Співвідношення 30:2 • глибина 5–6 см",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TacticalStatusPill(
                text = "Цикл #$completedCycles",
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(136.dp)
                    .scale(pulseScale)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = if (beatPulseActive) 0.25f else 0.12f))
                    .border(width = 2.5.dp, color = accentColor, shape = CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    if (phase == CprPhase.COMPRESSIONS) {
                        Text(
                            text = "$compressionCount / $COMPRESSIONS_PER_CYCLE",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (isRunning) "НАТИСКАЙТЕ" else "ГОТОВО",
                            style = MaterialTheme.typography.labelSmall,
                            color = accentColor
                        )
                    } else {
                        Text(
                            text = "$breathCount / $BREATH_BEATS_PER_CYCLE",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = tactical.warningAmber
                        )
                        Text(
                            text = "2 ВДИХИ",
                            style = MaterialTheme.typography.labelSmall,
                            color = tactical.warningAmber
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = if (phase == CprPhase.BREATHS) {
                "Виконайте 2 контрольних вдихи (по 1 сек) та поверніться до компресій."
            } else {
                "Ритм $CPR_BPM уд/хв • Тисніть по центру грудини без пауз понад 10 сек."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = { isRunning = !isRunning },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isRunning) tactical.dangerCrimson else tactical.criticalAccent,
                    contentColor = if (isRunning) Color.White else tactical.onCriticalAccent
                )
            ) {
                Icon(
                    imageVector = if (isRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = null
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isRunning) "Пауза" else "Старт СЛР",
                    fontWeight = FontWeight.SemiBold
                )
            }

            OutlinedButton(
                onClick = {
                    isRunning = false
                    phase = CprPhase.COMPRESSIONS
                    compressionCount = 0
                    breathCount = 0
                    completedCycles = 0
                    onCyclesChanged(0)
                },
                modifier = Modifier.height(48.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Скинути"
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        FilterChip(
            selected = hapticEnabled,
            onClick = { hapticEnabled = !hapticEnabled },
            label = {
                Text(
                    text = if (hapticEnabled) "Віброімпульс 110 уд/хв: УВІМК" else "Віброімпульс: ВИМК",
                    style = MaterialTheme.typography.labelMedium
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Vibration,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            }
        )
    }
}

private fun triggerCprHapticPulse(context: Context, durationMs: Long, amplitude: Int) {
    try {
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vibrator?.hasVibrator() == true) {
            vibrator.vibrate(VibrationEffect.createOneShot(durationMs, amplitude.coerceIn(1, 255)))
        }
    } catch (_: SecurityException) {
        // Ignore if vibration permission is unavailable on specific hardware
    }
}
