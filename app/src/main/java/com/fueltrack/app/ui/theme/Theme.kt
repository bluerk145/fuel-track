package com.fueltrack.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/**
 * v1.3 品牌配色：统一青绿色系，提供完整浅色 / 深色色板。
 * 不使用系统动态取色，避免真机取色后整体变灰。
 */
private val LightColors = lightColorScheme(
    primary = Color(0xFF00796B),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFB2DFDB),
    onPrimaryContainer = Color(0xFF00251F),
    secondary = Color(0xFF00897B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCCECE8),
    onSecondaryContainer = Color(0xFF00201C),
    tertiary = Color(0xFF26A69A),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD3F2EE),
    onTertiaryContainer = Color(0xFF00201C),
    background = Color(0xFFF3FBF9),
    onBackground = Color(0xFF14201D),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF14201D),
    surfaceVariant = Color(0xFFDFF0EC),
    onSurfaceVariant = Color(0xFF3F4F4B),
    outline = Color(0xFF6F7F7B),
    outlineVariant = Color(0xFFC3D3CF),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF4DD0C4),
    onPrimary = Color(0xFF00332C),
    primaryContainer = Color(0xFF005048),
    onPrimaryContainer = Color(0xFFB2DFDB),
    secondary = Color(0xFF66D9CC),
    onSecondary = Color(0xFF00201C),
    secondaryContainer = Color(0xFF005047),
    onSecondaryContainer = Color(0xFFCCECE8),
    tertiary = Color(0xFF80DDD3),
    onTertiary = Color(0xFF00332C),
    tertiaryContainer = Color(0xFF005048),
    onTertiaryContainer = Color(0xFFD3F2EE),
    background = Color(0xFF0D1513),
    onBackground = Color(0xFFDDE5E2),
    surface = Color(0xFF141D1A),
    onSurface = Color(0xFFDDE5E2),
    surfaceVariant = Color(0xFF1F2A27),
    onSurfaceVariant = Color(0xFFBCC9C5),
    outline = Color(0xFF869692),
    outlineVariant = Color(0xFF3F4F4B),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC)
)

@Composable
fun FuelTrackTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colors = if (darkTheme) DarkColors else LightColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            window.statusBarColor = colors.background.toArgb()
            window.navigationBarColor = colors.background.toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }
    MaterialTheme(colorScheme = colors, content = content)
}
