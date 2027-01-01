package com.twobits.given.ui.settings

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
import com.twobits.given.domain.NOT_TAX_ADVICE
import com.twobits.given.domain.RULES_2026

/** Given's settings: what every TwoBits app has (Pro, AI, theme, About), then the tax rules it follows. */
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
                Text("Tax rules for 2026", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(RULES_2026, style = MaterialTheme.typography.bodyMedium)
                Text(NOT_TAX_ADVICE, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
