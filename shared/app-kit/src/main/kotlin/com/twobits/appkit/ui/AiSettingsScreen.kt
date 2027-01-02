package com.twobits.appkit.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.twobits.appkit.AiJob
import com.twobits.appkit.AppProfile
import com.twobits.appkit.ai.AiJobSettings
import com.twobits.appkit.ai.AiSource
import com.twobits.appkit.ai.LocalLlmManager
import com.twobits.appkit.di.sharedId
import com.twobits.billing.BillingManager
import com.twobits.billing.SubscriptionTier
import com.twobits.core.localmodels.LocalLlmModel
import com.twobits.core.localmodels.LocalModelState
import com.twobits.design.components.LocalModelPanel
import com.twobits.design.components.LocalModelStatus
import com.twobits.design.components.TwoBitsTopAppBar
import com.twobits.items.AiSettingsStore
import com.twobits.items.AiSetup
import com.twobits.items.ui.AiSetupCard
import com.twobits.localai.work.SharedModelDownloadWorker
import com.twobits.network.llm.CloudLlmVendor
import com.twobits.securestore.ipc.SharedCredentialClient
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class AiSettingsViewModel
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        val profile: AppProfile,
        private val keys: AiSettingsStore,
        private val jobs: AiJobSettings,
        private val local: LocalLlmManager,
        private val siblings: SharedCredentialClient,
        billing: BillingManager,
    ) : ViewModel() {
        val setup: StateFlow<AiSetup> = keys.setup.stateIn(viewModelScope, SharingStarted.Eagerly, AiSetup())
        val sources: StateFlow<Map<String, AiSource>> =
            jobs.sources(profile.jobs.map { it.op }).stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
        val modelStates: StateFlow<Map<LocalLlmModel, LocalModelState>> = local.llmStates
        val selectedModel: StateFlow<LocalLlmModel?> = local.selectedLlm
        val hasPro: StateFlow<Boolean> =
            billing.subscriptionTier.map { it == SubscriptionTier.Pro }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

        init {
            // A key saved in another TwoBits app is picked up here without pasting.
            viewModelScope.launch { keys.key(keys.setup.first().vendor) }
        }

        fun setVendor(vendor: CloudLlmVendor) = viewModelScope.launch { keys.setVendor(vendor) }

        fun setModel(model: String) = viewModelScope.launch { keys.setModel(model) }

        // A key saved or removed here is saved or removed in the sibling TwoBits apps too, so a
        // deleted key isn't read back from another app.
        fun saveKey(key: String) =
            viewModelScope.launch {
                val vendor = setup.value.vendor
                keys.saveKey(vendor, key)
                withContext(NonCancellable) { siblings.mirror(vendor.sharedId(), key.trim()) }
            }

        // The siblings go first: a lookup here in between would otherwise find the key
        // missing locally and read it straight back from a sibling. Leaving the screen
        // mid-way must not leave it behind in them either.
        fun clearKey() =
            viewModelScope.launch {
                val vendor = setup.value.vendor
                withContext(NonCancellable) {
                    siblings.clear(vendor.sharedId())
                    keys.clearKey(vendor)
                }
            }

        fun setSource(
            op: String,
            source: AiSource,
        ) = viewModelScope.launch { jobs.set(op, source) }

        fun download(model: LocalLlmModel) = SharedModelDownloadWorker.enqueue(context, model, notificationIcon = android.R.drawable.stat_sys_download)

        fun delete(model: LocalLlmModel) = local.deleteLlm(model)

        fun select(model: LocalLlmModel) = local.selectLlm(model)
    }

/** AI settings: the person's own key, where each AI job runs, and the on-device models. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AiSettingsScreen(
    onBack: () -> Unit,
    onOpenPro: () -> Unit,
    viewModel: AiSettingsViewModel = hiltViewModel(),
) {
    val setup by viewModel.setup.collectAsStateWithLifecycle()
    val sources by viewModel.sources.collectAsStateWithLifecycle()
    val states by viewModel.modelStates.collectAsStateWithLifecycle()
    val selected by viewModel.selectedModel.collectAsStateWithLifecycle()
    val hasPro by viewModel.hasPro.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TwoBitsTopAppBar(title = "AI settings", onNavigateBack = onBack)
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                SourceSummary(hasPro, setup.hasKey, states.values.any { it is LocalModelState.Ready }, onOpenPro)
            }
            item {
                AiSetupCard(
                    setup = setup,
                    onVendor = viewModel::setVendor,
                    onModel = viewModel::setModel,
                    onSaveKey = viewModel::saveKey,
                    onClearKey = viewModel::clearKey,
                )
            }
            item { Text("Where each job runs", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
            items(viewModel.profile.jobs, key = { it.op }) { job ->
                JobSourceCard(job, sources[job.op] ?: AiSource.AUTO) { viewModel.setSource(job.op, it) }
            }
            item {
                LocalModelPanel(
                    sectionLabel = "On-device models",
                    sectionSubtitle = "Free and private. Gemma 4 reads photos too. Models try the GPU first.",
                    models = LocalLlmModel.entries.toList(),
                    status = { (states[it] ?: LocalModelState.Absent).toStatus() },
                    selected = selected,
                    onSelect = viewModel::select,
                    onPrimaryAction = viewModel::download,
                    primaryActionLabel = "Download",
                    primaryActionIcon = Icons.Default.CloudDownload,
                    onDelete = viewModel::delete,
                    name = { it.displayName + if (it.visionCapable) " · reads photos" else "" },
                    sizeLabel = { it.sizeLabel },
                    description = { it.description },
                    progressLabel = "Downloading",
                    huggingFaceUrl = { it.huggingFacePageUrl },
                )
            }
        }
    }
}

@Composable
private fun SourceSummary(
    hasPro: Boolean,
    hasKey: Boolean,
    hasModel: Boolean,
    onOpenPro: () -> Unit,
) {
    val lines =
        listOfNotNull(
            if (hasPro) "Pro is active" else null,
            if (hasKey) "your key is saved" else null,
            if (hasModel) "an on-device model is downloaded" else null,
        )
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                if (lines.isEmpty()) "No AI is set up yet" else lines.joinToString(", ").replaceFirstChar { it.uppercase() },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "Pick Pro, add your own key from OpenAI, Anthropic or Google, or download a free model that runs on this phone.",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (!hasPro) {
                androidx.compose.material3.TextButton(onClick = onOpenPro) { Text("See Pro") }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JobSourceCard(
    job: AiJob,
    source: AiSource,
    onPick: (AiSource) -> Unit,
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(job.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(job.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AiSource.entries.filter { it != AiSource.ON_DEVICE || job.onDevice }.forEach { option ->
                    FilterChip(selected = option == source, onClick = { onPick(option) }, label = { Text(option.label) })
                }
            }
            Text(source.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

internal fun LocalModelState.toStatus(): LocalModelStatus =
    when (this) {
        is LocalModelState.Absent -> LocalModelStatus.NotAvailable
        is LocalModelState.Acquiring -> LocalModelStatus.InProgress(progressPercent)
        is LocalModelState.Ready -> LocalModelStatus.Ready
        is LocalModelState.Error -> LocalModelStatus.Error(message)
    }
