package com.twobits.hoardr.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Category
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.twobits.appkit.ui.AppKitSettingsSection
import com.twobits.design.components.SettingsEntryCard

/** Hoardr's settings: item types, then what every TwoBits app has (Pro, AI, theme, About). */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenTypes: () -> Unit,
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
                SettingsEntryCard(
                    icon = Icons.Default.Category,
                    title = "Item types",
                    subtitle = "Fields, values and views for each kind of thing you keep",
                    onClick = onOpenTypes,
                )
            }
            item {
                AppKitSettingsSection(
                    onOpenPro = onOpenPro,
                    onOpenAiSettings = onOpenAiSettings,
                    onOpenWhatsNew = onOpenWhatsNew,
                    onOpenDebugLog = onOpenDebugLog,
                )
            }
        }
    }
}
