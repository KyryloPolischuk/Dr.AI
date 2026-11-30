package com.tacmed.ai.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tacmed.ai.ui.theme.LocalTacticalColors

/**
 * Apple HIG + Material 3 inspired rounded glassmorphism card tuned for the tactical olive/black palette.
 */
@Composable
fun TacticalGlassCard(
    modifier: Modifier = Modifier,
    accentBorderColor: Color? = null,
    containerColor: Color? = null,
    cornerRadius: Dp = 22.dp,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val tactical = LocalTacticalColors.current
    val shape = RoundedCornerShape(cornerRadius)
    val baseFill = containerColor ?: tactical.glassSurface
    val borderColor = accentBorderColor ?: tactical.glassBorder
    val sheenBrush = Brush.verticalGradient(
        colors = if (tactical.isDark) {
            listOf(Color.White.copy(alpha = 0.06f), Color.Transparent)
        } else {
            listOf(Color.White.copy(alpha = 0.55f), Color.Transparent)
        }
    )

    Surface(
        modifier = modifier,
        shape = shape,
        color = baseFill,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = if (tactical.isDark) 2.dp else 1.dp,
        shadowElevation = if (tactical.isDark) 0.dp else 2.dp
    ) {
        Box(
            modifier = Modifier
                .clip(shape)
                .background(sheenBrush)
        ) {
            Column(
                modifier = Modifier.padding(contentPadding),
                content = content
            )
        }
    }
}

/**
 * Compact pill badge used for offline indicators, Tier telemetry, and safety status tags.
 */
@Composable
fun TacticalStatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = containerColor,
        border = BorderStroke(1.dp, contentColor.copy(alpha = 0.35f))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}
