package com.twobits.given.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.twobits.items.ui.AppAccent
import com.twobits.items.ui.TwoBitsAppTheme

/** Given's rose accent (design doc: #FF9EC2 on dark), clear of the other apps' colours. */
val GivenAccent =
    AppAccent(
        light = Color(0xFFB0306A),
        onLight = Color.White,
        lightContainer = Color(0xFFFFD9E6),
        dark = Color(0xFFFF9EC2),
        onDark = Color(0xFF4A0A26),
        darkContainer = Color(0xFF5C1834),
    )

@Composable
fun GivenTheme(content: @Composable () -> Unit) = TwoBitsAppTheme(GivenAccent, content = content)
