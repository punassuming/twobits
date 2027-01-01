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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.twobits.given.BuildConfig
import com.twobits.given.domain.NOT_TAX_ADVICE
import com.twobits.given.domain.RULES_2026
import com.twobits.items.AiSettingsStore
import com.twobits.items.AiSetup
import com.twobits.items.ui.AiSetupCard
import com.twobits.network.llm.CloudLlmVendor
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel
    @Inject
    constructor(
        private val settings: AiSettingsStore,
    ) : ViewModel() {
        val setup: StateFlow<AiSetup> = settings.setup.stateIn(viewModelScope, SharingStarted.Eagerly, AiSetup())

        init {
            // A key saved in another TwoBits app is picked up here without pasting.
            viewModelScope.launch { settings.key(settings.setup.first().vendor) }
        }

        fun setVendor(vendor: CloudLlmVendor) = viewModelScope.launch { settings.setVendor(vendor) }

        fun setModel(model: String) = viewModelScope.launch { settings.setModel(model) }

        fun saveKey(key: String) = viewModelScope.launch { settings.saveKey(setup.value.vendor, key) }

        fun clearKey() = viewModelScope.launch { settings.clearKey(setup.value.vendor) }
    }

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val setup by viewModel.setup.collectAsStateWithLifecycle()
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
                AiSetupCard(
                    setup = setup,
                    onVendor = { viewModel.setVendor(it) },
                    onModel = { viewModel.setModel(it) },
                    onSaveKey = { viewModel.saveKey(it) },
                    onClearKey = { viewModel.clearKey() },
                )
            }
            item {
                Text("Tax rules for 2026", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(RULES_2026, style = MaterialTheme.typography.bodyMedium)
                Text(NOT_TAX_ADVICE, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                Text("Given ${BuildConfig.VERSION_NAME} · no account, your gifts stay on this phone", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
