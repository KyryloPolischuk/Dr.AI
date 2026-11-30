package com.tacmed.ai.ui.widgets

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tacmed.ai.ui.components.InlineWidgetSurface
import com.tacmed.ai.ui.components.TacticalStatusPill
import com.tacmed.ai.ui.theme.LocalTacticalColors
import kotlinx.coroutines.delay

private enum class TourniquetAlertTier {
    NORMAL,        // 0 - 59 min
    WARNING_60,    // 60 - 89 min
    HIGH_ALERT_90, // 90 - 119 min
    CRITICAL_120   // >= 120 min
}

/**
 * Dynamic inline Tourniquet Elapsed Timer embedded inside Dr. AI response cards
 * whenever massive bleeding / tourniquet symptoms are triggered.
 * Displays visual threshold warnings at 60 / 90 / 120 minutes.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TourniquetTimerWidget(
    modifier: Modifier = Modifier,
    initialAppliedAtEpochMs: Long? = null,
    initialLocation: String? = null,
    onRecordTourniquetApplied: (locationUk: String, appliedAtEpochMs: Long) -> Unit = { _, _ -> }
) {
    val tactical = LocalTacticalColors.current
    val limbOptions = remember {
        listOf("Ліва рука", "Права рука", "Ліва нога", "Права нога")
    }

    var selectedLimb by remember { mutableStateOf(initialLocation ?: limbOptions[3]) }
    var isRunning by remember { mutableStateOf(initialAppliedAtEpochMs != null) }
    var appliedAtMs by remember { mutableLongStateOf(initialAppliedAtEpochMs ?: 0L) }
    var elapsedSeconds by remember {
        mutableLongStateOf(
            if (initialAppliedAtEpochMs != null) {
                ((System.currentTimeMillis() - initialAppliedAtEpochMs) / 1000L).coerceAtLeast(0L)
            } else {
                0L
            }
        )
    }
    var flashTick by remember { mutableStateOf(false) }

    LaunchedEffect(isRunning) {
        while (isRunning) {
            delay(1_000L)
            elapsedSeconds += 1L
            flashTick = !flashTick
        }
    }

    val elapsedMinutes = elapsedSeconds / 60L
    val alertTier = when {
        elapsedMinutes >= 120L -> TourniquetAlertTier.CRITICAL_120
        elapsedMinutes >= 90L -> TourniquetAlertTier.HIGH_ALERT_90
        elapsedMinutes >= 60L -> TourniquetAlertTier.WARNING_60
        else -> TourniquetAlertTier.NORMAL
    }

    val tierColor by animateColorAsState(
        targetValue = when (alertTier) {
            TourniquetAlertTier.NORMAL -> tactical.criticalAccent
            TourniquetAlertTier.WARNING_60 -> tactical.warningAmber
            TourniquetAlertTier.HIGH_ALERT_90 -> tactical.warningOrange
            TourniquetAlertTier.CRITICAL_120 -> if (flashTick) tactical.dangerCrimson else Color(0xFFB91C1C)
        },
        label = "tourniquet_tier_color"
    )

    val statusTextUk = when (alertTier) {
        TourniquetAlertTier.NORMAL -> "Норма (0–59 хв) • Зафіксуйте час накладання (ЧЧ:ХХ)"
        TourniquetAlertTier.WARNING_60 -> "⚠️ 60+ хв: оцініть можливість конверсії турнікета!"
        TourniquetAlertTier.HIGH_ALERT_90 -> "⚠️ 90+ хв: підвищений ризик ішемії — прискорте евакуацію!"
        TourniquetAlertTier.CRITICAL_120 -> "🚨 120+ хв: КРИТИЧНИЙ ЧАС — НЕ знімайте без лікаря!"
    }

    InlineWidgetSurface(
        modifier = modifier,
        accentBorderColor = tierColor.copy(alpha = if (isRunning || alertTier != TourniquetAlertTier.NORMAL) 0.9f else 0.45f)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Timer,
                    contentDescription = null,
                    tint = tierColor,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = "Таймер турнікета",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Попередження: 60 / 90 / 120 хв",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            TacticalStatusPill(
                text = when (alertTier) {
                    TourniquetAlertTier.NORMAL -> "$elapsedMinutes хв"
                    TourniquetAlertTier.WARNING_60 -> "60+ ХВ"
                    TourniquetAlertTier.HIGH_ALERT_90 -> "90+ ХВ"
                    TourniquetAlertTier.CRITICAL_120 -> "120+ ХВ"
                },
                containerColor = tierColor.copy(alpha = 0.18f),
                contentColor = tierColor
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(tierColor.copy(alpha = 0.12f))
                .padding(vertical = 12.dp, horizontal = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = formatElapsedHms(elapsedSeconds),
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.ExtraBold
                    ),
                    color = tierColor
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (alertTier != TourniquetAlertTier.NORMAL) {
                        Icon(
                            imageVector = Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = tierColor,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text(
                        text = statusTextUk,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            limbOptions.forEach { limb ->
                FilterChip(
                    selected = selectedLimb == limb,
                    onClick = { selectedLimb = limb },
                    label = { Text(text = limb, style = MaterialTheme.typography.labelMedium) }
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    if (!isRunning && appliedAtMs == 0L) {
                        appliedAtMs = System.currentTimeMillis()
                    }
                    isRunning = !isRunning
                },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isRunning) tactical.warningAmber else tactical.criticalAccent,
                    contentColor = tactical.onCriticalAccent
                )
            ) {
                Icon(
                    imageVector = if (isRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = null
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isRunning) "Пауза" else "Запустити",
                    fontWeight = FontWeight.SemiBold
                )
            }

            OutlinedButton(
                onClick = {
                    isRunning = false
                    elapsedSeconds = 0L
                    appliedAtMs = 0L
                },
                modifier = Modifier.height(48.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(imageVector = Icons.Rounded.Refresh, contentDescription = "Скинути")
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = {
                    val now = System.currentTimeMillis()
                    if (appliedAtMs == 0L) appliedAtMs = now
                    onRecordTourniquetApplied(selectedLimb, appliedAtMs)
                }
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = tactical.safeGreen,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Кровотечу зупинено",
                    style = MaterialTheme.typography.labelMedium,
                    color = tactical.safeGreen
                )
            }

            TextButton(
                onClick = {
                    elapsedSeconds += 30L * 60L
                    if (appliedAtMs == 0L) {
                        appliedAtMs = System.currentTimeMillis() - elapsedSeconds * 1000L
                    }
                }
            ) {
                Text(
                    text = "+30 хв (тест)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun formatElapsedHms(totalSeconds: Long): String {
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return "%02d:%02d:%02d".format(hours, minutes, seconds)
}
