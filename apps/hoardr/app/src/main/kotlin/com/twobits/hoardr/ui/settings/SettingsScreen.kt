package com.twobits.hoardr.ui.settings

import androidx.compose.runtime.Composable
import com.twobits.appkit.ui.KitSettingsScreen

/** Hoardr's settings tab: what every TwoBits app has (Pro, AI, theme, About); item types are their own tab. */
@Composable
fun SettingsScreen(
    onOpenPro: () -> Unit,
    onOpenAiSettings: () -> Unit,
    onOpenWhatsNew: () -> Unit,
    onOpenDebugLog: () -> Unit,
) {
    KitSettingsScreen(
        onOpenPro = onOpenPro,
        onOpenAiSettings = onOpenAiSettings,
        onOpenWhatsNew = onOpenWhatsNew,
        onOpenDebugLog = onOpenDebugLog,
    )
}
