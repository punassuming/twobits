package com.twobits.hoardr.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.twobits.items.ui.AppAccent
import com.twobits.items.ui.TwoBitsAppTheme

/** Hoardr's violet (design doc: #B49CFF on dark). */
val HoardrAccent =
    AppAccent(
        light = Color(0xFF5B3FC4),
        onLight = Color.White,
        lightContainer = Color(0xFFE6DEFF),
        dark = Color(0xFFB49CFF),
        onDark = Color(0xFF22115E),
        darkContainer = Color(0xFF3A2A78),
    )

@Composable
fun HoardrTheme(content: @Composable () -> Unit) = TwoBitsAppTheme(HoardrAccent, content = content)
