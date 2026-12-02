package com.tacmed.ai.ui.screens.startup

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tacmed.ai.R
import com.tacmed.ai.ui.theme.LocalTacticalColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val SplashLightBg = Color(0xFFC2CCB9)
private val SplashLightText = Color(0xFF0A0A0A)
private val SplashDarkText = Color(0xFFF4F3EC)

private val SplashPieceRed = Color(0xFFEB1C24)
private val SplashPiecePink = Color(0xFFFF8692)

/**
 * Exact Jetpack Compose Canvas recreation of the Dr. AI Figma prototype splash animation (~2.1s):
 * - Chunky bold cross (~212dp bounding box, ~60dp thick pill arms, generous inner/outer curves).
 * - Phase 1 (0.00s - 0.45s): Diagonal separation -> Red top V & Pink bottom inverted ^ with vertical gap.
 * - Phase 2 (0.45s - 1.00s): Pull both inward while rotating +90° to interlock into a 45° tilted X.
 * - Phase 3 (1.00s - 1.50s): Rotate interlocked X by +45° with crisp spring settle into upright +.
 * - Phase 4 (1.50s - 2.10s): Brief hold on completed upright cross, then transition onward.
 */
@Composable
fun SplashScreen(
    onSplashFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tactical = LocalTacticalColors.current

    val redAngle = remember { Animatable(0f) }
    val offsetX = remember { Animatable(0.14f) }
    val offsetY = remember { Animatable(-0.14f) }

    val logoAlpha = remember { Animatable(0f) }
    val wordmarkAlpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch {
            logoAlpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
            )
        }
        launch {
            delay(250L)
            wordmarkAlpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing)
            )
        }

        // Phase 1 (0.00s – 0.45s): Diagonal start -> Red on top as V, Pink on bottom as inverted ^
        val p1Spec = tween<Float>(durationMillis = 450, easing = FastOutSlowInEasing)
        val p1Rot = launch { redAngle.animateTo(45f, p1Spec) }
        val p1X = launch { offsetX.animateTo(0f, p1Spec) }
        val p1Y = launch { offsetY.animateTo(-0.165f, p1Spec) }
        p1Rot.join()
        p1X.join()
        p1Y.join()

        // Phase 2 (0.45s – 1.00s): Pull inward toward center while rotating into tilted X (45° cross)
        val p2Spec = tween<Float>(durationMillis = 550, easing = FastOutSlowInEasing)
        val p2Rot = launch { redAngle.animateTo(135f, p2Spec) }
        val p2Y = launch { offsetY.animateTo(0f, p2Spec) }
        p2Rot.join()
        p2Y.join()

        // Phase 3 (1.00s – 1.50s): Rotate interlocked X by +45° into upright + with crisp spring settle
        redAngle.animateTo(
            targetValue = 180f,
            animationSpec = spring(
                dampingRatio = 0.68f,
                stiffness = Spring.StiffnessMediumLow
            )
        )

        // Phase 4 (1.50s – 2.10s): Brief calm hold on the completed upright medical cross
        delay(560L)
        onSplashFinished()
    }

    // Match the exact main Assistant screen background for a seamless Splash -> Home transition
    val backgroundModifier = if (tactical.isDark) {
        Modifier.background(
            Brush.verticalGradient(colors = listOf(tactical.canvasTop, tactical.canvasBottom))
        )
    } else {
        Modifier.background(SplashLightBg)
    }

    val wordmarkColor = if (tactical.isDark) SplashDarkText else SplashLightText

    Box(
        modifier = modifier
            .fillMaxSize()
            .then(backgroundModifier)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // 320dp Canvas gives full unclipped motion room while the interlocked upright + spans ~214dp
        Canvas(
            modifier = Modifier
                .size(320.dp)
                .align(Alignment.Center)
                .alpha(logoAlpha.value)
        ) {
            val canvasDim = size.minDimension
            val armLength = canvasDim * 0.238f       // ~76.dp from center to end-cap center
            val strokeThickness = canvasDim * 0.190f // ~60.8.dp chunky pill thickness -> ~213.dp total cross
            val dx = offsetX.value * canvasDim
            val dy = offsetY.value * canvasDim

            val currentRedAngle = redAngle.value
            val currentPinkAngle = currentRedAngle + 180f

            // Piece 2 (Secondary): Soft Coral Pink (#FF8692) -> Top + Left arms when upright
            translate(left = -dx, top = -dy) {
                rotate(degrees = currentPinkAngle, pivot = center) {
                    drawChunkyRoundedLShape(
                        color = SplashPiecePink,
                        center = center,
                        armLength = armLength,
                        thickness = strokeThickness
                    )
                }
            }

            // Piece 1 (Primary): Bright Red (#EB1C24) -> Right + Bottom arms overlapping center when upright
            translate(left = dx, top = dy) {
                rotate(degrees = currentRedAngle, pivot = center) {
                    drawChunkyRoundedLShape(
                        color = SplashPieceRed,
                        center = center,
                        armLength = armLength,
                        thickness = strokeThickness
                    )
                }
            }
        }

        // Clean modern geometric sans-serif "Dr. AI" wordmark anchored in the lower third
        Text(
            text = stringResource(id = R.string.app_name),
            style = TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontSize = 35.sp,
                lineHeight = 40.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.5.sp
            ),
            color = wordmarkColor,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 92.dp)
                .alpha(wordmarkAlpha.value)
        )
    }
}

/**
 * Draws a chunky, bold 90-degree rounded L-shape matching the Figma "Start Animated light.png" proportions:
 * thick rounded pill arms (~60dp), smooth rounded outer corner at [center], and generous concave inner elbow fillet.
 */
private fun DrawScope.drawChunkyRoundedLShape(
    color: Color,
    center: Offset,
    armLength: Float,
    thickness: Float
) {
    val cx = center.x
    val cy = center.y

    val lPath = Path().apply {
        moveTo(cx - armLength, cy)
        lineTo(cx, cy)
        lineTo(cx, cy - armLength)
    }

    drawPath(
        path = lPath,
        color = color,
        style = Stroke(
            width = thickness,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
    )

    // Generous smooth concave inner elbow fillet bridging the two perpendicular bars tangentially
    val halfT = thickness * 0.5f
    val filletRadius = thickness * 0.42f
    val innerX = cx - halfT
    val innerY = cy - halfT

    val filletPath = Path().apply {
        moveTo(innerX, innerY)
        lineTo(innerX - filletRadius, innerY)
        quadraticTo(innerX, innerY, innerX, innerY - filletRadius)
        close()
    }
    drawPath(path = filletPath, color = color)
}
