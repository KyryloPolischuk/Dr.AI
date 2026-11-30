package com.tacmed.ai.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tacmed.ai.ui.theme.DrAiCrossCoral
import com.tacmed.ai.ui.theme.DrAiCrossCrimson
import com.tacmed.ai.ui.theme.LocalTacticalColors

/**
 * Primary Dr. AI surface card aligned with the Figma aesthetic:
 * Obsidian Black in Dark mode / Warm White in Light mode with generous 24dp corners,
 * crisp 1dp border, and subtle Apple HIG top sheen.
 */
@Composable
fun TacticalGlassCard(
    modifier: Modifier = Modifier,
    accentBorderColor: Color? = null,
    containerColor: Color? = null,
    cornerRadius: Dp = 24.dp,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val tactical = LocalTacticalColors.current
    val shape = RoundedCornerShape(cornerRadius)
    val baseFill = containerColor ?: tactical.cardSurface
    val borderColor = accentBorderColor ?: if (tactical.isDark) {
        Color.White.copy(alpha = 0.08f)
    } else {
        Color.White.copy(alpha = 0.80f)
    }
    val sheenBrush = Brush.verticalGradient(
        colors = if (tactical.isDark) {
            listOf(Color.White.copy(alpha = 0.045f), Color.Transparent)
        } else {
            listOf(Color.White.copy(alpha = 0.50f), Color.Transparent)
        }
    )

    Surface(
        modifier = modifier,
        shape = shape,
        color = baseFill,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = if (tactical.isDark) 4.dp else 3.dp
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
 * Nested card container used for dynamic inline widgets embedded inside an AI response card.
 */
@Composable
fun InlineWidgetSurface(
    modifier: Modifier = Modifier,
    accentBorderColor: Color? = null,
    contentPadding: PaddingValues = PaddingValues(14.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val tactical = LocalTacticalColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = tactical.nestedCardSurface,
        border = BorderStroke(1.dp, accentBorderColor ?: tactical.cardBorder)
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            content = content
        )
    }
}

/**
 * Compact pill badge used for Tier telemetry, clinical statuses, and safety verdicts.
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

/**
 * Signature Dr. AI rounded overlapping two-tone medical cross emblem matching the Figma draft.
 */
@Composable
fun DrAiLogoMark(
    modifier: Modifier = Modifier,
    size: Dp = 28.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val armThickness = w * 0.34f
        val radius = CornerRadius(armThickness / 2f, armThickness / 2f)
        val centerOffset = (w - armThickness) / 2f

        // Top-left coral-pink half of the rounded cross
        drawRoundRect(
            color = DrAiCrossCoral,
            topLeft = Offset(centerOffset, 0f),
            size = Size(armThickness, h * 0.68f),
            cornerRadius = radius
        )
        drawRoundRect(
            color = DrAiCrossCoral,
            topLeft = Offset(0f, centerOffset),
            size = Size(w * 0.68f, armThickness),
            cornerRadius = radius
        )

        // Bottom-right vivid crimson overlapping half of the rounded cross
        drawRoundRect(
            color = DrAiCrossCrimson,
            topLeft = Offset(centerOffset, h * 0.32f),
            size = Size(armThickness, h * 0.68f),
            cornerRadius = radius
        )
        drawRoundRect(
            color = DrAiCrossCrimson,
            topLeft = Offset(w * 0.32f, centerOffset),
            size = Size(w * 0.68f, armThickness),
            cornerRadius = radius
        )
    }
}

/**
 * Consistent centered Figma-style screen header placed over the tactical olive/sage canvas.
 */
@Composable
fun DrAiScreenHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailingAction: (@Composable () -> Unit)? = null
) {
    val tactical = LocalTacticalColors.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
            color = tactical.onCanvasPrimary,
            textAlign = TextAlign.Center
        )
        if (trailingAction != null) {
            Row(
                modifier = Modifier.align(Alignment.CenterEnd),
                verticalAlignment = Alignment.CenterVertically
            ) {
                trailingAction()
            }
        }
    }
}
