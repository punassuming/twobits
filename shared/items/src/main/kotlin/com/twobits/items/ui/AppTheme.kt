package com.twobits.items.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** One app's accent in the TwoBits family: a deep shade for light mode and a bright one for dark. */
data class AppAccent(
    val light: Color,
    val onLight: Color,
    val lightContainer: Color,
    val dark: Color,
    val onDark: Color,
    val darkContainer: Color,
)

/** The family's dark tile colour and neutrals, shared by every app (design doc: #0F1318 tile). */
private val DarkBackground = Color(0xFF0F1318)
private val DarkSurface = Color(0xFF151A21)
private val DarkSurfaceHigh = Color(0xFF1E252E)
private val DarkSurfaceHighest = Color(0xFF28303B)
private val DarkOnSurface = Color(0xFFE6E9EF)
private val DarkOnSurfaceVariant = Color(0xFFA9B1BE)
private val LightBackground = Color(0xFFF8F9FB)
private val LightSurfaceHigh = Color(0xFFECEEF2)
private val LightSurfaceHighest = Color(0xFFE3E6EB)
private val LightOnSurface = Color(0xFF1A1D23)
private val LightOnSurfaceVariant = Color(0xFF555C68)
private val Good = Color(0xFF6FD39B)

/** The family theme in one app's accent, for the new apps (Given, Hoardr, Ruled). */
@Composable
fun TwoBitsAppTheme(
    accent: AppAccent,
    dark: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val scheme =
        if (dark) {
            darkColorScheme(
                primary = accent.dark,
                onPrimary = accent.onDark,
                primaryContainer = accent.darkContainer,
                onPrimaryContainer = accent.dark,
                secondary = Good,
                background = DarkBackground,
                onBackground = DarkOnSurface,
                surface = DarkSurface,
                onSurface = DarkOnSurface,
                surfaceVariant = DarkSurfaceHigh,
                onSurfaceVariant = DarkOnSurfaceVariant,
                surfaceContainerLowest = DarkBackground,
                surfaceContainerLow = DarkSurface,
                surfaceContainer = DarkSurface,
                surfaceContainerHigh = DarkSurfaceHigh,
                surfaceContainerHighest = DarkSurfaceHighest,
            )
        } else {
            lightColorScheme(
                primary = accent.light,
                onPrimary = accent.onLight,
                primaryContainer = accent.lightContainer,
                onPrimaryContainer = accent.light,
                background = LightBackground,
                onBackground = LightOnSurface,
                surface = LightBackground,
                onSurface = LightOnSurface,
                surfaceVariant = LightSurfaceHigh,
                onSurfaceVariant = LightOnSurfaceVariant,
                surfaceContainerHigh = LightSurfaceHigh,
                surfaceContainerHighest = LightSurfaceHighest,
            )
        }
    MaterialTheme(colorScheme = scheme, content = content)
}
