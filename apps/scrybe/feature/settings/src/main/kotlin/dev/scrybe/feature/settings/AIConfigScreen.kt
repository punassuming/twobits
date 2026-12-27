package dev.scrybe.feature.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.twobits.billing.SubscriptionTier
import com.twobits.core.localmodels.LocalLlmModel
import com.twobits.core.localmodels.LocalModelAcquisition
import com.twobits.core.localmodels.LocalModelState
import com.twobits.core.pro.ExecutionMode
import com.twobits.design.components.AiCredentialsDock
import com.twobits.design.components.AiNoKeyChip
import com.twobits.design.components.AiNoKeyWarning
import com.twobits.design.components.AiProManagedCard
import com.twobits.design.components.AiSectionCard
import com.twobits.design.components.AiSourceSegment
import com.twobits.design.components.CallBudgetCard
import com.twobits.design.components.CallBudgetEntry
import com.twobits.design.components.LocalModelBackendInfo
import com.twobits.design.components.LocalModelPanel
import com.twobits.design.components.LocalModelPicker
import com.twobits.design.components.LocalModelStatus
import com.twobits.design.components.ModelRadioList
import com.twobits.design.components.ModelStorageSection
import com.twobits.design.components.SettingsRowDefaults
import com.twobits.design.components.SettingsSwitchRow
import com.twobits.design.components.TwoBitsTopAppBar
import com.twobits.localai.LocalBackendUiState
import com.twobits.network.llm.CloudEmbeddingModel
import com.twobits.network.llm.CloudLlmVendor
import dev.scrybe.core.common.ScrybeLayoutDefaults
import dev.scrybe.core.localai.LibraryEmbeddingStatus
import dev.scrybe.core.localai.ModelFileDetector
import dev.scrybe.core.model.LocalEmbeddingModel
import dev.scrybe.core.model.LocalWhisperModel
import dev.scrybe.core.model.OpenAiTranscriptionModel
import dev.scrybe.core.model.OpenAiTransformModel

private fun LocalModelState.toStatus(): LocalModelStatus =
    when (this) {
        is LocalModelState.Absent -> LocalModelStatus.NotAvailable
        is LocalModelState.Acquiring -> LocalModelStatus.InProgress(progressPercent)
        is LocalModelState.Ready -> LocalModelStatus.Ready
        is LocalModelState.Error -> LocalModelStatus.Error(message)
    }

private fun LocalBackendUiState.toInfo(
    onCheck: () -> Unit,
    onRetryGpu: () -> Unit,
): LocalModelBackendInfo =
    LocalModelBackendInfo(
        headline = headline,
        detail = detail,
        onGpu = onGpu,
        checking = checking,
        checkResult = checkResult,
        checkFailed = checkFailed,
        onCheck = onCheck,
        onRetryGpu = if (canRetryGpu) onRetryGpu else null,
    )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AIConfigScreen(
    onBack: () -> Unit,
    initialTab: Int = 0,
    onNavigateToFileManager: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
    byokViewModel: ByokVendorViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()
    val byokState by byokViewModel.uiState.collectAsState()
    val textKeyMissing =
        if (byokState.vendor == CloudLlmVendor.OPENAI) uiState.apiKey.isBlank() else !byokState.hasSavedKey
    val whisperStates by viewModel.whisperStates.collectAsState()
    val storedSpokenLanguages by viewModel.spokenLanguages.collectAsState()
    var spokenLanguagesText by remember { mutableStateOf<String?>(null) }
    val selectedWhisperModel by viewModel.selectedWhisperModel.collectAsState()
    val llmStates by viewModel.llmStates.collectAsState()
    val llmBackends by viewModel.llmBackends.collectAsState()
    val embeddingStates by viewModel.embeddingStates.collectAsState()
    val searchByMeaningSource by viewModel.searchByMeaningSource.collectAsState()
    val libraryEmbeddingStatus by viewModel.libraryEmbeddingStatus.collectAsState()
    val cloudEmbeddingModel by viewModel.cloudEmbeddingModel.collectAsState()
    val cloudEmbeddingKeyMissing by viewModel.cloudEmbeddingKeyMissing.collectAsState()
    val selectedLlmModel by viewModel.selectedLlmModel.collectAsState()
    val orphanedFileDetails by viewModel.orphanedFileDetails.collectAsState()
    val installedFileDetails by viewModel.installedFileDetails.collectAsState()

    val activity = LocalContext.current as? android.app.Activity
    val hasPro = uiState.subscriptionTier is SubscriptionTier.Pro
    val selectedTransformModel = OpenAiTransformModel.fromApiName(uiState.transformModel)
    val selectedTranscriptionModel = OpenAiTranscriptionModel.fromApiName(uiState.transcriptionModel)
    var showTransformModelPicker by remember { mutableStateOf(false) }
    var selectedTab by rememberSaveable { mutableStateOf(initialTab) }

    LaunchedEffect(selectedTab) {
        if (selectedTab == 1) {
            viewModel.refreshModelStorage()
            viewModel.refreshLlmBackends()
        }
    }

    // A single picker for the whole Models tab — the target model is identified from the picked
    // file's own name (ModelFileDetector, via viewModel.importModel) instead of requiring a
    // pre-selected model row, so this replaces what used to be one launcher per model family.
    val importLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let { viewModel.importModel(it) }
        }
    val unmatchedImportUri by viewModel.unmatchedImportUri.collectAsState()

    // Derived from uiState on every recomposition rather than captured once in rememberSaveable:
    // the old snapshot was taken before DataStore emitted the real values and never re-synced, so
    // the control could permanently display BYOK while the stored preference was actually LOCAL —
    // hiding exactly the misconfiguration that silently routes diarization/insights on-device.
    val transcriptionMode =
        executionModeFromSegment(
            when {
                uiState.transcriptionProvider == "LOCAL" -> "local"
                hasPro -> "pro"
                else -> "byok"
            },
        )
    val featuresMode =
        executionModeFromSegment(
            when {
                uiState.aiFeaturesProvider == "LOCAL" -> "local"
                hasPro -> "pro"
                else -> "byok"
            },
        )

    val searchMode =
        executionModeFromSegment(
            when {
                searchByMeaningSource != "CLOUD" -> "local"
                hasPro -> "pro"
                else -> "byok"
            },
        )
    // Keys are saved in two places above (OpenAI's, and the other vendors'), so look again
    // whenever either changes or another model is picked.
    LaunchedEffect(cloudEmbeddingModel, uiState.apiKey, byokState.vendor, byokState.hasSavedKey) {
        viewModel.refreshCloudEmbeddingKeyState(cloudEmbeddingModel)
    }

    Scaffold(
        topBar = {
            TwoBitsTopAppBar(title = "AI configuration", onNavigateBack = onBack)
        },
    ) { paddingValues ->
        Column(modifier = Modifier.fillMaxSize().padding(paddingValues)) {
            TabRow(selectedTabIndex = selectedTab) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Configuration") })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Models") })
            }
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = ScrybeLayoutDefaults.screenHorizontalPadding),
                contentAlignment = Alignment.TopCenter,
            ) {
                if (selectedTab == 1) {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(vertical = 12.dp)
                                .fillMaxWidth()
                                .widthIn(max = ScrybeLayoutDefaults.contentMaxWidth),
                        verticalArrangement = Arrangement.spacedBy(ScrybeLayoutDefaults.screenVerticalSpacing),
                    ) {
                        ImportModelCard(onImport = { importLauncher.launch(arrayOf("*/*")) })
                        ModelStorageSection(
                            storageDirPath = viewModel.storageDirPath,
                            installed = installedFileDetails,
                            orphaned = orphanedFileDetails,
                            onClearOrphaned = { viewModel.clearOrphanedStorage() },
                            onOpenFileManager = onNavigateToFileManager,
                        )
                        LocalModelPanel(
                            sectionLabel = "Speech-to-text",
                            models = LocalWhisperModel.entries.toList(),
                            status = { (whisperStates[it] ?: LocalModelState.Absent).toStatus() },
                            selected = selectedWhisperModel,
                            onSelect = { viewModel.selectWhisperModel(it) },
                            onPrimaryAction = { viewModel.downloadWhisperModel(it) },
                            primaryActionLabel = "Download",
                            primaryActionIcon = Icons.Default.CloudDownload,
                            onDelete = { viewModel.deleteWhisperModel(it) },
                            // Same auto-detecting launcher the LLM panel below uses — see its
                            // onImport comment for why one shared launcher covers both panels.
                            onImport = { importLauncher.launch(arrayOf("*/*")) },
                            name = { it.displayName },
                            sizeLabel = { it.sizeLabel },
                            description = { it.description },
                            progressLabel = "Downloading",
                            isImportOnly = { it.acquisition is LocalModelAcquisition.ImportFile },
                        )
                        LocalModelPanel(
                            sectionLabel = "On-device LLM",
                            sectionSubtitle =
                                "Text models try the GPU first and stay on the CPU if it fails. " +
                                    "Speech-to-text and search by meaning always run on the CPU.",
                            models = LocalLlmModel.entries.toList(),
                            backend = { model ->
                                llmBackends[model]?.toInfo(
                                    onCheck = { viewModel.checkLlmBackend(model) },
                                    onRetryGpu = { viewModel.retryLlmGpu(model) },
                                )
                            },
                            status = { (llmStates[it] ?: LocalModelState.Absent).toStatus() },
                            selected = selectedLlmModel,
                            onSelect = { viewModel.selectLlmModel(it) },
                            onPrimaryAction = { viewModel.downloadLlmModel(it) },
                            primaryActionLabel = "Download",
                            primaryActionIcon = Icons.Default.CloudDownload,
                            onDelete = { viewModel.deleteLlmModel(it) },
                            // Reuses the same auto-detecting launcher as the top-level ImportModelCard
                            // above rather than a model-targeted one: ModelFileDetector identifies the
                            // right model from the picked file's own name regardless of which row
                            // triggered the picker, and falls back to ManualModelImportDialog on a
                            // miss — more robust than trusting the row to match the file, and it means
                            // this row-level affordance (added for parity with Shelf Snap/PriceDrop's
                            // per-row Import button) needs no separate launcher/state of its own.
                            onImport = { importLauncher.launch(arrayOf("*/*")) },
                            name = { it.displayName },
                            sizeLabel = { it.sizeLabel },
                            description = { it.description },
                            progressLabel = "Downloading",
                            huggingFaceUrl = { it.huggingFacePageUrl },
                            isImportOnly = { it.acquisition is LocalModelAcquisition.ImportFile },
                        )
                        LocalModelPanel(
                            sectionLabel = "Search by meaning",
                            sectionSubtitle =
                                "Find recordings by what they're about, not only the words you type. Runs on this phone; " +
                                    "a cloud model can be picked instead in Configuration.",
                            models = LocalEmbeddingModel.entries.toList(),
                            status = { (embeddingStates[it] ?: LocalModelState.Absent).toStatus() },
                            selected = LocalEmbeddingModel.default,
                            onSelect = {},
                            onPrimaryAction = { viewModel.downloadEmbeddingModel(it) },
                            primaryActionLabel = "Download",
                            primaryActionIcon = Icons.Default.CloudDownload,
                            onDelete = { viewModel.deleteEmbeddingModel(it) },
                            name = { it.displayName },
                            sizeLabel = { it.sizeLabel },
                            description = { it.description },
                            progressLabel = "Downloading",
                            huggingFaceUrl = { it.huggingFacePageUrl },
                        )
                    }
                    return@Box
                }
                Column(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 12.dp)
                            .fillMaxWidth()
                            .widthIn(max = ScrybeLayoutDefaults.contentMaxWidth),
                    verticalArrangement = Arrangement.spacedBy(ScrybeLayoutDefaults.screenVerticalSpacing),
                ) {
                    AiCredentialsDock(
                        proLabel = "Scrybe Pro",
                        proPrice = ScrybePlan.plan.pricing.monthlyLabel,
                        hasPro = hasPro,
                        apiKey = uiState.apiKey,
                        isValidating = uiState.apiKeyValidationStatus == ApiKeyValidationStatus.Validating,
                        validationMessage = uiState.apiKeyValidationMessage,
                        isKeyValid =
                            when (uiState.apiKeyValidationStatus) {
                                ApiKeyValidationStatus.Valid -> true
                                ApiKeyValidationStatus.Invalid -> false
                                else -> null
                            },
                        onApiKeyChange = viewModel::updateApiKey,
                        onSave = viewModel::saveApiKey,
                        onClear = viewModel::clearApiKey,
                        onTest = viewModel::testApiConnection,
                        onUpgrade = { activity?.let { viewModel.startProPurchase(it) } },
                    )

                    ByokVendorCard(
                        state = byokState,
                        onSelectVendor = byokViewModel::selectVendor,
                        onSelectModel = byokViewModel::selectModel,
                        onDraftKeyChange = byokViewModel::updateDraftKey,
                        onSaveKey = byokViewModel::saveKey,
                        onClearKey = byokViewModel::clearKey,
                    )

                    val scheme = MaterialTheme.colorScheme
                    val callBudgetEntries =
                        buildList {
                            add(CallBudgetEntry("Transcription", 1, scheme.primary))
                            if (uiState.enableSpeakerIdentification) add(CallBudgetEntry("Speakers", 2, scheme.tertiary))
                            if (uiState.enableInsightAnalysis) add(CallBudgetEntry("Insights", 2, scheme.onSurfaceVariant))
                            add(CallBudgetEntry("Transforms", 2, scheme.outline))
                        }
                    CallBudgetCard(
                        entries = callBudgetEntries,
                        title = "API calls per session",
                        totalLabel = { "~$it calls/session" },
                        footnote =
                            "Per session. " +
                                buildList {
                                    add("Transcription = 1 call")
                                    if (uiState.enableSpeakerIdentification) {
                                        add("Speaker ID = 2 (timestamped re-transcription + assignment)")
                                    }
                                    if (uiState.enableInsightAnalysis) add("Insights = 2 (sentiment + topics)")
                                    add("Transforms = 1–2 per transform applied")
                                }.joinToString(" · ") + ".",
                    )

                    AiSectionCard(
                        icon = Icons.Default.Mic,
                        title = "Transcription",
                        chip = { if (transcriptionMode == ExecutionMode.BYOK && uiState.apiKey.isBlank()) AiNoKeyChip() },
                    ) {
                        AiSourceSegment(
                            selected = transcriptionMode.toSegment(),
                            hasPro = hasPro,
                            onChange = { seg ->
                                val mode = executionModeFromSegment(seg)
                                viewModel.setTranscriptionProvider(if (mode == ExecutionMode.LOCAL) "LOCAL" else "OPENAI")
                            },
                        )
                        when (transcriptionMode) {
                            ExecutionMode.PRO -> {
                                AiProManagedCard(
                                    description = "Transcription through TwoBits Pro. Pro subscription active, so no personal key needed.",
                                )
                            }

                            ExecutionMode.BYOK, ExecutionMode.OFF -> {
                                if (uiState.apiKey.isBlank()) {
                                    AiNoKeyWarning()
                                } else {
                                    Text(
                                        "Transcription model",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    ModelRadioList(
                                        models = OpenAiTranscriptionModel.entries.toList(),
                                        selected = selectedTranscriptionModel,
                                        onSelect = { viewModel.setTranscriptionModel(it) },
                                        name = { it.title },
                                        subtitle = { it.subtitle },
                                        costLabel = { it.costLabel },
                                    )
                                }
                            }

                            ExecutionMode.LOCAL -> {
                                LocalModelPicker(
                                    models = LocalWhisperModel.entries.toList(),
                                    status = { (whisperStates[it] ?: LocalModelState.Absent).toStatus() },
                                    selected = selectedWhisperModel,
                                    onSelect = { viewModel.selectWhisperModel(it) },
                                    name = { it.displayName },
                                    sizeLabel = { it.sizeLabel },
                                    onManageModels = { selectedTab = 1 },
                                )
                            }
                        }
                        // On-device Whisper reads this too: one language is passed to the model, and
                        // several let a multilingual model detect the language itself.
                        OutlinedTextField(
                            value = spokenLanguagesText ?: storedSpokenLanguages,
                            onValueChange = {
                                spokenLanguagesText = it
                                viewModel.setSpokenLanguages(it)
                            },
                            singleLine = true,
                            label = { Text("Spoken languages") },
                            supportingText = {
                                Text("Comma-separated, e.g. English, Korean — keeps multilingual recordings in their original languages")
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    AiSectionCard(
                        icon = Icons.Default.AutoAwesome,
                        title = "Transforms & Profiles",
                        chip = { if (featuresMode == ExecutionMode.BYOK && textKeyMissing) AiNoKeyChip() },
                    ) {
                        AiSourceSegment(
                            selected = featuresMode.toSegment(),
                            hasPro = hasPro,
                            onChange = { seg ->
                                val mode = executionModeFromSegment(seg)
                                viewModel.setAiFeaturesProvider(if (mode == ExecutionMode.LOCAL) "LOCAL" else "OPENAI")
                            },
                        )
                        when (featuresMode) {
                            ExecutionMode.PRO -> {
                                AiProManagedCard(
                                    description = "AI transforms managed by Pro subscription. No personal key needed.",
                                )
                            }

                            ExecutionMode.BYOK, ExecutionMode.OFF -> {
                                if (textKeyMissing) {
                                    AiNoKeyWarning(
                                        text = "No ${byokState.vendor.displayName} key yet. Add it under \"Your own key: text AI\" above.",
                                    )
                                }
                                if (byokState.vendor == CloudLlmVendor.OPENAI) {
                                    SettingOptionRow(
                                        title = "Transform model",
                                        value = selectedTransformModel?.title ?: "Select",
                                        onClick = { showTransformModelPicker = true },
                                    )
                                } else {
                                    SettingOptionRow(
                                        title = "Transform model",
                                        value = byokState.vendor.modelOrDefault(byokState.modelApiName).title,
                                        supportingText = "Change it under \"Your own key: text AI\"",
                                        onClick = {},
                                    )
                                }
                            }

                            ExecutionMode.LOCAL -> {
                                LocalModelPicker(
                                    models = LocalLlmModel.entries.toList(),
                                    status = { (llmStates[it] ?: LocalModelState.Absent).toStatus() },
                                    selected = selectedLlmModel,
                                    onSelect = { viewModel.selectLlmModel(it) },
                                    name = { it.displayName },
                                    sizeLabel = { it.sizeLabel },
                                    onManageModels = { selectedTab = 1 },
                                )
                            }
                        }
                    }

                    AiSectionCard(
                        icon = Icons.Default.Search,
                        title = "Search by meaning",
                        chip = { if (searchMode == ExecutionMode.BYOK && cloudEmbeddingKeyMissing) AiNoKeyChip() },
                    ) {
                        AiSourceSegment(
                            selected = searchMode.toSegment(),
                            hasPro = hasPro,
                            onChange = { seg ->
                                val mode = executionModeFromSegment(seg)
                                viewModel.setSearchByMeaningSource(if (mode == ExecutionMode.LOCAL) "LOCAL" else "CLOUD")
                            },
                        )
                        when (searchMode) {
                            ExecutionMode.PRO -> {
                                AiProManagedCard(
                                    description =
                                        "Search by meaning through TwoBits Pro. Recording titles, tags and transcript " +
                                            "text go to OpenAI to be compared.",
                                )
                            }

                            ExecutionMode.BYOK, ExecutionMode.OFF -> {
                                if (cloudEmbeddingKeyMissing) {
                                    AiNoKeyWarning(text = embeddingKeyHint(cloudEmbeddingModel.vendor))
                                }
                                Text(
                                    "Embedding model",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                ModelRadioList(
                                    models = CloudEmbeddingModel.entries.toList(),
                                    selected = cloudEmbeddingModel,
                                    onSelect = { viewModel.setCloudEmbeddingModel(it) },
                                    name = { it.title },
                                    subtitle = { it.supportingText },
                                    costLabel = { it.costLabel },
                                )
                                Text(
                                    "Recording titles, tags and transcript text go to the model's company with your key.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            ExecutionMode.LOCAL -> {
                                LocalModelPicker(
                                    models = LocalEmbeddingModel.entries.toList(),
                                    status = { (embeddingStates[it] ?: LocalModelState.Absent).toStatus() },
                                    selected = LocalEmbeddingModel.default,
                                    onSelect = {},
                                    name = { it.displayName },
                                    sizeLabel = { it.sizeLabel },
                                    onManageModels = { selectedTab = 1 },
                                )
                            }
                        }
                        HorizontalDivider()
                        LibraryEmbeddingRow(
                            status = libraryEmbeddingStatus,
                            sendsToCloud = searchMode != ExecutionMode.LOCAL,
                            onEmbedAll = viewModel::embedAllRecordings,
                        )
                    }

                    AiSectionCard(icon = Icons.Default.Insights, title = "Analysis") {
                        SettingsSwitchRow(
                            contentPadding = SettingsRowDefaults.insetContentPadding,
                            title = "Speaker identification",
                            subtitle = "Color-code multiple voices in transcript",
                            checked = uiState.enableSpeakerIdentification,
                            onCheckedChange = viewModel::setEnableSpeakerIdentification,
                        )
                        HorizontalDivider()
                        SettingsSwitchRow(
                            contentPadding = SettingsRowDefaults.insetContentPadding,
                            title = "Insight extraction",
                            subtitle = "Pull tasks and action items from transcripts with AI",
                            checked = uiState.enableInsightAnalysis,
                            onCheckedChange = viewModel::setEnableInsightAnalysis,
                        )
                        HorizontalDivider()
                        SettingsSwitchRow(
                            contentPadding = SettingsRowDefaults.insetContentPadding,
                            title = "AI call debug",
                            subtitle = "Log every AI request/response (transcription, diarization, insights) to Settings → Debug log",
                            checked = uiState.debugDiarization,
                            onCheckedChange = viewModel::setDebugDiarization,
                        )
                    }
                }
            }
        }
    }

    if (showTransformModelPicker) {
        ModelPickerDialog(
            title = "Transform model",
            models = OpenAiTransformModel.entries.toList(),
            selected = selectedTransformModel,
            name = { it.title },
            subtitle = { it.supportingText },
            costLabel = { it.costSummary },
            onDismiss = { showTransformModelPicker = false },
            onSelect = { viewModel.setTransformModel(it.apiName) },
        )
    }

    if (unmatchedImportUri != null) {
        ManualModelImportDialog(
            onDismiss = { viewModel.dismissUnmatchedImport() },
            onSelectWhisper = { viewModel.importUnmatchedAsWhisper(it) },
            onSelectLlm = { viewModel.importUnmatchedAsLlm(it) },
        )
    }
}

/** Where to add the key a cloud embedding model needs: OpenAI's has its own panel, the rest share one. */
private fun embeddingKeyHint(vendor: CloudLlmVendor): String =
    if (vendor == CloudLlmVendor.OPENAI) {
        "No OpenAI key yet. Add it in the credentials panel above."
    } else {
        "No ${vendor.displayName} key yet. Pick ${vendor.displayName} under \"Your own key: text AI\" above to add one."
    }

/**
 * Fallback for a picked file [ModelFileDetector] couldn't identify from its name alone (a
 * user-renamed copy, an unrecognized filename) — lets the user force the target model instead
 * of the import silently failing.
 */
@Composable
private fun ManualModelImportDialog(
    onDismiss: () -> Unit,
    onSelectWhisper: (LocalWhisperModel) -> Unit,
    onSelectLlm: (LocalLlmModel) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Couldn't identify this file") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Pick which model to import it as:",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                Text(
                    "Speech-to-text",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
                )
                LocalWhisperModel.entries.forEach { model ->
                    Text(
                        text = model.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable { onSelectWhisper(model) }
                                .padding(vertical = 10.dp),
                    )
                }
                Text(
                    "On-device LLM",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                )
                LocalLlmModel.entries.forEach { model ->
                    Text(
                        text = model.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable { onSelectLlm(model) }
                                .padding(vertical = 10.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun ImportModelCard(
    onImport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    "Import a model file",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    "Already have a model downloaded elsewhere? Import it directly.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(onClick = onImport) {
                Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Import")
            }
        }
    }
}

@Composable
private fun <T> ModelPickerDialog(
    title: String,
    models: List<T>,
    selected: T?,
    name: (T) -> String,
    subtitle: (T) -> String,
    costLabel: (T) -> String,
    onDismiss: () -> Unit,
    onSelect: (T) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                models.forEach { model ->
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelect(model)
                                    onDismiss()
                                }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = model == selected, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(name(model), style = MaterialTheme.typography.bodyMedium)
                            Text(
                                subtitle(model),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            val cost = costLabel(model)
                            if (cost.isNotBlank()) {
                                Text(
                                    cost,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * Search by meaning's library index: every recording is embedded ahead of time, new ones a little
 * after they're transcribed, and Embed all now catches up the rest at once (Rich, Dec 27).
 */
@Composable
private fun LibraryEmbeddingRow(
    status: LibraryEmbeddingStatus,
    sendsToCloud: Boolean,
    onEmbedAll: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Recordings embedded ahead of time", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(
            libraryEmbeddingText(status, sendsToCloud),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val running = status as? LibraryEmbeddingStatus.Running
        if (running != null && running.total > 0) {
            LinearProgressIndicator(progress = { running.done.toFloat() / running.total }, modifier = Modifier.fillMaxWidth())
        }
        OutlinedButton(
            onClick = onEmbedAll,
            enabled = running == null && status != LibraryEmbeddingStatus.Unavailable,
        ) { Text("Embed all now") }
    }
}

internal fun libraryEmbeddingText(
    status: LibraryEmbeddingStatus,
    sendsToCloud: Boolean,
): String {
    val where =
        if (sendsToCloud) {
            " New transcripts go to the embedding model as they're made, even if you never search."
        } else {
            " This runs on the phone."
        }
    return when (status) {
        LibraryEmbeddingStatus.NotRun -> "New recordings are embedded a few seconds after they're transcribed.$where"
        LibraryEmbeddingStatus.Unavailable -> "Set up search by meaning above to embed your recordings."
        is LibraryEmbeddingStatus.Running -> "Embedding recordings: ${status.done} of ${status.total} done."
        is LibraryEmbeddingStatus.UpToDate ->
            "All ${status.total} recording${if (status.total == 1) " is" else "s are"} embedded." +
                (if (status.newlyEmbedded > 0) " ${status.newlyEmbedded} were added just now." else "") + where
        LibraryEmbeddingStatus.Failed -> "Embedding stopped partway: the model or service failed. Try Embed all now again."
    }
}
