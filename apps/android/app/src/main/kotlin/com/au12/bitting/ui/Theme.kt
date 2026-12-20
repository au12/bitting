package com.au12.bitting.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp

// The icon's colours: deep navy and brass.
private val Navy = Color(0xFF24344D)
private val NavyDeep = Color(0xFF111926)
private val Brass = Color(0xFFD7A94B)
private val BrassLight = Color(0xFFF2D58E)

private val Light = lightColorScheme(
    primary = Color(0xFF2A4166),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD9E3F5),
    onPrimaryContainer = Color(0xFF0F213D),
    secondary = Color(0xFF8A6420),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF6E3BC),
    onSecondaryContainer = Color(0xFF2C1E00),
    tertiary = Color(0xFF8A6420),
    background = Color(0xFFF6F7F9),
    onBackground = Color(0xFF181C22),
    surface = Color(0xFFF6F7F9),
    onSurface = Color(0xFF181C22),
    surfaceVariant = Color(0xFFE2E6EC),
    onSurfaceVariant = Color(0xFF4A5260),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFEFF1F5),
    surfaceContainerHigh = Color(0xFFE9ECF1),
    surfaceContainerHighest = Color(0xFFE2E6EC),
    outline = Color(0xFF8A919D),
    outlineVariant = Color(0xFFD3D8E0),
    error = Color(0xFFB3261E),
)

private val Dark = darkColorScheme(
    primary = BrassLight,
    onPrimary = Color(0xFF3A2A00),
    primaryContainer = Color(0xFF5A4413),
    onPrimaryContainer = Color(0xFFFBE7B8),
    secondary = Brass,
    onSecondary = Color(0xFF2C1E00),
    secondaryContainer = Color(0xFF3B3322),
    onSecondaryContainer = Color(0xFFF6E3BC),
    tertiary = Color(0xFFAFC6EE),
    background = Color(0xFF0F151F),
    onBackground = Color(0xFFE3E6EC),
    surface = Color(0xFF0F151F),
    onSurface = Color(0xFFE3E6EC),
    surfaceVariant = Color(0xFF2A3342),
    onSurfaceVariant = Color(0xFFB7BFCC),
    surfaceContainerLowest = NavyDeep,
    surfaceContainerLow = Color(0xFF161E2B),
    surfaceContainer = Color(0xFF1A2331),
    surfaceContainerHigh = Color(0xFF212B3B),
    surfaceContainerHighest = Navy,
    outline = Color(0xFF7D8696),
    outlineVariant = Color(0xFF323C4D),
    error = Color(0xFFF2B8B5),
)

@Immutable
data class StatusColors(val good: Color, val warn: Color, val bad: Color)

val LocalStatus = staticCompositionLocalOf { StatusColors(Color(0xFF2E7D32), Color(0xFFB26A00), Color(0xFFB3261E)) }

val Mono = FontFamily.Monospace

@Composable
fun BittingTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val status = if (dark) StatusColors(Color(0xFF81C995), Color(0xFFF6C26B), Color(0xFFF2B8B5))
    else StatusColors(Color(0xFF2E7D32), Color(0xFFA15C00), Color(0xFFB3261E))
    val base = Typography()
    MaterialTheme(
        colorScheme = if (dark) Dark else Light,
        typography = base.copy(
            titleLarge = base.titleLarge.copy(fontSize = 21.sp),
            labelSmall = base.labelSmall.copy(letterSpacing = 0.2.sp),
        ),
    ) {
        androidx.compose.runtime.CompositionLocalProvider(LocalStatus provides status, content = content)
    }
}

val MonoSmall = TextStyle(fontFamily = Mono, fontSize = 12.5.sp)
