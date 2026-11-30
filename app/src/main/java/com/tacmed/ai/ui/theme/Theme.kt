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
 * Extended tactical color tokens for glassmorphism cards and clinical warning states.
 */
data class TacticalExtendedColors(
    val glassSurface: Color,
    val glassBorder: Color,
    val criticalAccent: Color,
    val onCriticalAccent: Color,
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
        glassSurface = TacticalGlassCardDark,
        glassBorder = TacticalGlassBorderDark,
        criticalAccent = TacticalLimeAccent,
        onCriticalAccent = TacticalLimeOnAccent,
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
    onSecondary = TacticalObsidianBlack,
    secondaryContainer = Color(0xFF2B2A22),
    onSecondaryContainer = TacticalKhaki,
    tertiary = Color(0xFF6B8454),
    onTertiary = TacticalObsidianBlack,
    background = TacticalObsidianBlack,
    onBackground = TacticalTextPrimaryDark,
    surface = TacticalDarkOliveSurface,
    onSurface = TacticalTextPrimaryDark,
    surfaceVariant = Color(0xFF1F271B),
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
    onSecondaryContainer = Color(0xFF3E3826),
    tertiary = Color(0xFF4F6B35),
    onTertiary = Color.White,
    background = TacticalParchmentLight,
    onBackground = TacticalTextPrimaryLight,
    surface = TacticalSurfaceLight,
    onSurface = TacticalTextPrimaryLight,
    surfaceVariant = Color(0xFFE8E6DA),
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
            glassSurface = TacticalGlassCardDark,
            glassBorder = TacticalGlassBorderDark,
            criticalAccent = TacticalLimeAccent,
            onCriticalAccent = TacticalLimeOnAccent,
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
            glassSurface = TacticalGlassCardLight,
            glassBorder = TacticalGlassBorderLight,
            criticalAccent = TacticalOlivePrimaryLight,
            onCriticalAccent = Color.White,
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
                window.statusBarColor = colorScheme.background.toArgb()
                @Suppress("DEPRECATION")
                window.navigationBarColor = colorScheme.surface.toArgb()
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
