package com.twobits.design

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * The one theme entry point for every TwoBits app: the app's colours with the family's DM Sans
 * type and rounded shapes. Every app's theme goes through here, so no app can end up with the
 * platform font or Material's sharper default corners again.
 */
@Composable
fun TwoBitsTheme(
    colorScheme: ColorScheme,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = colorScheme,
        typography = TwoBitsTypography,
        shapes = TwoBitsShapes,
        content = content,
    )
}

/** The family theme in one app's [accent], light or dark. */
@Composable
fun TwoBitsTheme(
    accent: AppAccent,
    dark: Boolean,
    content: @Composable () -> Unit,
) = TwoBitsTheme(twoBitsColorScheme(accent, dark), content)

/**
 * One app's accent in the TwoBits family: a deep shade for light mode and a bright one for dark,
 * each with its on-colour and a container for chips and selected rows (design doc: each app
 * gets its own accent and tinted surfaces; green, amber and red keep their shared meanings).
 */
data class AppAccent(
    val light: Color,
    val onLight: Color,
    val lightContainer: Color,
    val dark: Color,
    val onDark: Color,
    val darkContainer: Color,
)

/** Good outcomes only, in every app. */
private val GoodLight = Color(0xFF1E8E5A)
private val GoodDark = Color(0xFF88D7A8)

/** Pro and "check this" amber, in every app. */
private val AmberLight = Color(0xFF9A6A00)
private val AmberDark = Color(0xFFFFD580)

private val ErrorLight = Color(0xFFCC3333)
private val ErrorDark = Color(0xFFFF6B6B)

/**
 * A full colour scheme from an [accent]: every role set, so nothing falls back to Material's
 * stock purple. Surfaces are tinted towards the accent's hue, as the family design asks, from the
 * page background up through the raised cards; green, amber and red are the family's own.
 */
fun twoBitsColorScheme(
    accent: AppAccent,
    dark: Boolean,
): ColorScheme {
    val hue = hueOf(if (dark) accent.dark else accent.light)
    return if (dark) {
        val background = tone(hue, 0.28f, 0.075f)
        val onSurface = tone(hue, 0.30f, 0.92f)
        darkColorScheme(
            primary = accent.dark,
            onPrimary = accent.onDark,
            primaryContainer = accent.darkContainer,
            onPrimaryContainer = accent.dark,
            inversePrimary = accent.light,
            secondary = GoodDark,
            onSecondary = Color(0xFF003820),
            secondaryContainer = GoodDark.copy(alpha = 0.13f),
            onSecondaryContainer = Color(0xFFA4F2C5),
            tertiary = AmberDark,
            onTertiary = Color(0xFF3D2E00),
            tertiaryContainer = AmberDark.copy(alpha = 0.13f),
            onTertiaryContainer = Color(0xFFFFE98B),
            background = background,
            onBackground = onSurface,
            surface = background,
            onSurface = onSurface,
            surfaceVariant = tone(hue, 0.26f, 0.17f),
            onSurfaceVariant = tone(hue, 0.20f, 0.70f),
            surfaceTint = accent.dark,
            inverseSurface = onSurface,
            inverseOnSurface = background,
            error = ErrorDark,
            onError = Color(0xFF690000),
            errorContainer = Color(0xFF93000A),
            onErrorContainer = Color(0xFFFFDAD6),
            // 3:1 against the background, so text-field and outlined-button borders stay visible.
            outline = tone(hue, 0.22f, 0.45f),
            outlineVariant = tone(hue, 0.24f, 0.18f),
            scrim = Color.Black,
            surfaceBright = tone(hue, 0.26f, 0.20f),
            surfaceDim = background,
            surfaceContainerLowest = tone(hue, 0.28f, 0.06f),
            surfaceContainerLow = tone(hue, 0.28f, 0.095f),
            surfaceContainer = tone(hue, 0.28f, 0.11f),
            surfaceContainerHigh = tone(hue, 0.27f, 0.135f),
            surfaceContainerHighest = tone(hue, 0.26f, 0.165f),
        )
    } else {
        val background = tone(hue, 0.30f, 0.97f)
        val onSurface = tone(hue, 0.20f, 0.11f)
        lightColorScheme(
            primary = accent.light,
            onPrimary = accent.onLight,
            primaryContainer = accent.lightContainer,
            onPrimaryContainer = accent.light,
            inversePrimary = accent.dark,
            secondary = GoodLight,
            onSecondary = Color.White,
            secondaryContainer = GoodLight.copy(alpha = 0.09f),
            onSecondaryContainer = Color(0xFF003820),
            tertiary = AmberLight,
            onTertiary = Color.White,
            tertiaryContainer = AmberLight.copy(alpha = 0.09f),
            onTertiaryContainer = Color(0xFF3D2E00),
            background = background,
            onBackground = onSurface,
            surface = background,
            onSurface = onSurface,
            surfaceVariant = tone(hue, 0.24f, 0.91f),
            onSurfaceVariant = tone(hue, 0.14f, 0.36f),
            surfaceTint = accent.light,
            inverseSurface = onSurface,
            inverseOnSurface = background,
            error = ErrorLight,
            onError = Color.White,
            errorContainer = Color(0xFFFFDAD6),
            onErrorContainer = Color(0xFF410000),
            outline = tone(hue, 0.16f, 0.50f),
            outlineVariant = tone(hue, 0.20f, 0.86f),
            scrim = Color.Black,
            surfaceBright = Color.White,
            surfaceDim = tone(hue, 0.20f, 0.88f),
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = tone(hue, 0.30f, 0.955f),
            surfaceContainer = tone(hue, 0.28f, 0.94f),
            surfaceContainerHigh = tone(hue, 0.26f, 0.925f),
            surfaceContainerHighest = tone(hue, 0.24f, 0.905f),
        )
    }
}

/** The hue of [color] in degrees, 0 to 360. */
internal fun hueOf(color: Color): Float {
    val r = color.red
    val g = color.green
    val b = color.blue
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val d = max - min
    if (d == 0f) return 0f
    val h =
        when (max) {
            r -> ((g - b) / d).mod(6f)
            g -> (b - r) / d + 2f
            else -> (r - g) / d + 4f
        }
    return (h * 60f).mod(360f)
}

private fun tone(
    hue: Float,
    saturation: Float,
    lightness: Float,
): Color = Color.hsl(hue, saturation, lightness)
