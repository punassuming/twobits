package com.twobits.ruled.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.twobits.appkit.ui.AppKitSettingsSection

/** Ruled's settings: what every TwoBits app has (Pro, AI, theme, About), then how transcribing works and who Ruled is for. */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenPro: () -> Unit,
    onOpenAiSettings: () -> Unit,
    onOpenWhatsNew: () -> Unit,
    onOpenDebugLog: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                AppKitSettingsSection(
                    onOpenPro = onOpenPro,
                    onOpenAiSettings = onOpenAiSettings,
                    onOpenWhatsNew = onOpenWhatsNew,
                    onOpenDebugLog = onOpenDebugLog,
                )
            }
            item {
                Text("Transcribing", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "Recordings are transcribed by Ruled Pro, with an OpenAI key, or by a speech model on this phone, whichever AI settings " +
                        "picks. An OpenAI key saved in another TwoBits app is used here too. In the cloud, audio is sent only to be transcribed, " +
                        "and the recording stays on this phone.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            item { SpeechModelsSection() }
            item {
                Text("Who Ruled is for", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "Ruled is for students aged 13 and up. Ask your teacher before recording a class, and follow your school's rules on recordings and AI help.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}
