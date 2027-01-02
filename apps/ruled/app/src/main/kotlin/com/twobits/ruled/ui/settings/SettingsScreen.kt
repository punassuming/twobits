package com.twobits.ruled.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.School
import androidx.compose.runtime.Composable
import com.twobits.appkit.ui.KitSettingsNote
import com.twobits.appkit.ui.KitSettingsScreen

/** Ruled's settings tab: what every TwoBits app has (Pro, AI, theme, About), with transcribing and who Ruled is for. */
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
            title = "Transcribing",
            icon = Icons.Default.GraphicEq,
            body =
                "Recordings are transcribed by Ruled Pro, with an OpenAI key, or by a speech model on this phone, whichever AI settings " +
                    "picks. An OpenAI key saved in another TwoBits app is used here too. In the cloud, audio is sent only to be transcribed, " +
                    "and the recording stays on this phone.",
        ) {
            SpeechModelsSection()
        }
        KitSettingsNote(
            title = "Who Ruled is for",
            icon = Icons.Default.School,
            body =
                "Ruled is for students aged 13 and up. Ask your teacher before recording a class, and follow your school's rules on " +
                    "recordings and AI help.",
        )
    }
}
