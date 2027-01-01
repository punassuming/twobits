package com.twobits.ruled.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.twobits.items.ui.AppAccent
import com.twobits.items.ui.TwoBitsAppTheme

/** Ruled's highlighter lime (design doc: #D4F25C on dark), with a deep olive for light mode so text stays readable. */
val RuledAccent =
    AppAccent(
        light = Color(0xFF4F6B00),
        onLight = Color.White,
        lightContainer = Color(0xFFE2F7A6),
        dark = Color(0xFFD4F25C),
        onDark = Color(0xFF263500),
        darkContainer = Color(0xFF3A4E00),
    )

@Composable
fun RuledTheme(content: @Composable () -> Unit) = TwoBitsAppTheme(RuledAccent, content = content)
