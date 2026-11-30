package com.tacmed.ai.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.tacmed.ai.data.preferences.AppThemeMode

/**
 * Extended Dr. AI tactical color tokens combining Figma's olive/sage canvas & obsidian/white
 * cards with tactical khaki, lime critical accents, and floating liquid-glass navigation surfaces.
 */
data class TacticalExtendedColors(
    val canvasTop: Color,
    val canvasBottom: Color,
    val onCanvasPrimary: Color,
    val onCanvasSecondary: Color,
    val cardSurface: Color,
    val nestedCardSurface: Color,
    val cardBorder: Color,
    val navGlassSurface: Color,
    val navGlassRim: Color,
    val criticalAccent: Color,
    val onCriticalAccent: Color,
    val brandCoral: Color,
    val brandCrimson: Color,
    val warningAmber: Color,
    val warningAmberContainer: Color,
    val warningOrange: Color,
    val dangerCrimson: Color,
    val dangerCrimsonContainer: Color,
    val safeGreen: Color,
    val safeGreenContainer: Color,
    val khakiAccent: Color,
    val isDark: Boolean
)

val LocalTacticalColors = staticCompositionLocalOf {
    TacticalExtendedColors(
        canvasTop = TacticalOliveCanvasDarkTop,
        canvasBottom = TacticalOliveCanvasDarkBottom,
        onCanvasPrimary = Color.White,
        onCanvasSecondary = Color(0xFFE1E8DC),
        cardSurface = TacticalObsidianCard,
        nestedCardSurface = TacticalObsidianNested,
        cardBorder = TacticalGlassBorderDark,
        navGlassSurface = TacticalNavGlassDark,
        navGlassRim = TacticalNavRimDark,
        criticalAccent = TacticalLimeAccent,
        onCriticalAccent = TacticalLimeOnAccent,
        brandCoral = DrAiCrossCoral,
        brandCrimson = DrAiCrossCrimson,
        warningAmber = TacticalAlertAmber,
        warningAmberContainer = TacticalAlertAmberContainerDark,
        warningOrange = TacticalAlertOrange,
        dangerCrimson = TacticalAlertCrimson,
        dangerCrimsonContainer = TacticalAlertCrimsonContainerDark,
        safeGreen = TacticalSuccessGreen,
        safeGreenContainer = TacticalSuccessContainerDark,
        khakiAccent = TacticalKhaki,
        isDark = true
    )
}

private val TacticalDarkColorScheme = darkColorScheme(
    primary = TacticalLimeAccent,
    onPrimary = TacticalLimeOnAccent,
    primaryContainer = TacticalOliveContainer,
    onPrimaryContainer = TacticalLimeAccent,
    secondary = TacticalKhaki,
    onSecondary = TacticalObsidianCard,
    secondaryContainer = Color(0xFF28271F),
    onSecondaryContainer = TacticalKhaki,
    tertiary = Color(0xFF7B9365),
    onTertiary = TacticalObsidianCard,
    background = TacticalOliveCanvasDarkTop,
    onBackground = Color.White,
    surface = TacticalObsidianCard,
    onSurface = TacticalTextPrimaryDark,
    surfaceVariant = TacticalObsidianNested,
    onSurfaceVariant = TacticalTextSecondaryDark,
    outline = TacticalGlassBorderDark,
    error = TacticalAlertCrimson,
    onError = Color.White,
    errorContainer = TacticalAlertCrimsonContainerDark,
    onErrorContainer = Color(0xFFFCA5A5)
)

private val TacticalLightColorScheme = lightColorScheme(
    primary = TacticalOlivePrimaryLight,
    onPrimary = Color.White,
    primaryContainer = TacticalLimeContainerLight,
    onPrimaryContainer = TacticalOlivePrimaryLight,
    secondary = TacticalKhakiSecondaryLight,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE7E2CF),
    onSecondaryContainer = Color(0xFF3A3422),
    tertiary = Color(0xFF4F6B35),
    onTertiary = Color.White,
    background = TacticalSageCanvasLightTop,
    onBackground = TacticalTextPrimaryLight,
    surface = TacticalWhiteCard,
    onSurface = TacticalTextPrimaryLight,
    surfaceVariant = TacticalWhiteNested,
    onSurfaceVariant = TacticalTextSecondaryLight,
    outline = TacticalGlassBorderLight,
    error = Color(0xFFDC2626),
    onError = Color.White,
    errorContainer = TacticalAlertCrimsonContainerLight,
    onErrorContainer = Color(0xFF7F1D1D)
)

@Composable
fun TacMedTheme(
    themeMode: AppThemeMode = AppThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val useDarkTheme = when (themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    val colorScheme = if (useDarkTheme) TacticalDarkColorScheme else TacticalLightColorScheme
    val extendedColors = if (useDarkTheme) {
        TacticalExtendedColors(
            canvasTop = TacticalOliveCanvasDarkTop,
            canvasBottom = TacticalOliveCanvasDarkBottom,
            onCanvasPrimary = Color.White,
            onCanvasSecondary = Color(0xFFE4EBE0),
            cardSurface = TacticalObsidianCard,
            nestedCardSurface = TacticalObsidianNested,
            cardBorder = TacticalGlassBorderDark,
            navGlassSurface = TacticalNavGlassDark,
            navGlassRim = TacticalNavRimDark,
            criticalAccent = TacticalLimeAccent,
            onCriticalAccent = TacticalLimeOnAccent,
            brandCoral = DrAiCrossCoral,
            brandCrimson = DrAiCrossCrimson,
            warningAmber = TacticalAlertAmber,
            warningAmberContainer = TacticalAlertAmberContainerDark,
            warningOrange = TacticalAlertOrange,
            dangerCrimson = TacticalAlertCrimson,
            dangerCrimsonContainer = TacticalAlertCrimsonContainerDark,
            safeGreen = TacticalSuccessGreen,
            safeGreenContainer = TacticalSuccessContainerDark,
            khakiAccent = TacticalKhaki,
            isDark = true
        )
    } else {
        TacticalExtendedColors(
            canvasTop = TacticalSageCanvasLightTop,
            canvasBottom = TacticalSageCanvasLightBottom,
            onCanvasPrimary = TacticalTextPrimaryLight,
            onCanvasSecondary = Color(0xFF3B4536),
            cardSurface = TacticalWhiteCard,
            nestedCardSurface = TacticalWhiteNested,
            cardBorder = TacticalGlassBorderLight,
            navGlassSurface = TacticalNavGlassLight,
            navGlassRim = TacticalNavRimLight,
            criticalAccent = TacticalOlivePrimaryLight,
            onCriticalAccent = Color.White,
            brandCoral = DrAiCrossCoral,
            brandCrimson = DrAiCrossCrimson,
            warningAmber = Color(0xFFD97706),
            warningAmberContainer = Color(0xFFFEF3C7),
            warningOrange = Color(0xFFEA580C),
            dangerCrimson = Color(0xFFDC2626),
            dangerCrimsonContainer = TacticalAlertCrimsonContainerLight,
            safeGreen = Color(0xFF15803D),
            safeGreenContainer = Color(0xFFDCFCE7),
            khakiAccent = TacticalKhakiSecondaryLight,
            isDark = false
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                @Suppress("DEPRECATION")
                window.statusBarColor = extendedColors.canvasTop.toArgb()
                @Suppress("DEPRECATION")
                window.navigationBarColor = extendedColors.canvasBottom.toArgb()
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !useDarkTheme
                    isAppearanceLightNavigationBars = !useDarkTheme
                }
            }
        }
    }

    CompositionLocalProvider(LocalTacticalColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = TacMedTypography,
            content = content
        )
    }
}
