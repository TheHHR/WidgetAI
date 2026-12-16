@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.widgetai.app.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val LightColors = lightColorScheme(
    primary = Color(0xFF5645A5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE8DEFF),
    onPrimaryContainer = Color(0xFF211153),
    secondary = Color(0xFF635A76),
    secondaryContainer = Color(0xFFE9DEF9),
    onSecondaryContainer = Color(0xFF241C34),
    tertiary = Color(0xFF884B38),
    tertiaryContainer = Color(0xFFFFDBCF),
    onTertiaryContainer = Color(0xFF351006),
    background = Color(0xFFFCF8FF),
    onBackground = Color(0xFF1D1A24),
    surface = Color(0xFFFCF8FF),
    onSurface = Color(0xFF1D1A24),
    surfaceVariant = Color(0xFFE7E0EF),
    onSurfaceVariant = Color(0xFF494454),
    surfaceContainerLow = Color(0xFFF6F0FB),
    surfaceContainer = Color(0xFFF0EAF7),
    surfaceContainerHigh = Color(0xFFEBE4F2),
    outline = Color(0xFF7A7386),
    outlineVariant = Color(0xFFC9C1D2),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFCDBFFF),
    onPrimary = Color(0xFF322174),
    primaryContainer = Color(0xFF48368B),
    onPrimaryContainer = Color(0xFFE8DEFF),
    secondary = Color(0xFFCDC2DD),
    secondaryContainer = Color(0xFF4A4359),
    onSecondaryContainer = Color(0xFFE9DEF9),
    tertiary = Color(0xFFFFB59D),
    tertiaryContainer = Color(0xFF6C3525),
    onTertiaryContainer = Color(0xFFFFDBCF),
    surface = Color(0xFF15121B),
    onSurface = Color(0xFFE8E1EF),
    background = Color(0xFF15121B),
    onBackground = Color(0xFFE8E1EF),
    surfaceVariant = Color(0xFF494454),
    onSurfaceVariant = Color(0xFFC9C1D2),
    surfaceContainerLow = Color(0xFF1D1A24),
    surfaceContainer = Color(0xFF231F2B),
    surfaceContainerHigh = Color(0xFF2D2A36),
    outline = Color(0xFF958DA1),
    outlineVariant = Color(0xFF494454),
)

@Composable
internal fun WidgetTheme(
    darkOverride: Boolean?,
    dynamicColor: Boolean,
    content: @Composable () -> Unit,
) {
    val dark = darkOverride ?: isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> DarkColors
        else -> LightColors
    }
    MaterialExpressiveTheme(colorScheme = colors, content = content)
}
