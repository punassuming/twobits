package com.twobits.given.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.runtime.Composable
import com.twobits.appkit.ui.KitSettingsNote
import com.twobits.appkit.ui.KitSettingsScreen
import com.twobits.given.domain.NOT_TAX_ADVICE
import com.twobits.given.domain.RULES_2026

/** Given's settings tab: what every TwoBits app has (Pro, AI, theme, About), with the tax rules it follows. */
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
    ) {
        KitSettingsNote(
            title = "Tax rules for 2026",
            icon = Icons.AutoMirrored.Filled.ReceiptLong,
            body = RULES_2026,
            footnote = NOT_TAX_ADVICE,
        )
    }
}
