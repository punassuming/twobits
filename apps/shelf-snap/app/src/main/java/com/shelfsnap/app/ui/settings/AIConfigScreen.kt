package com.shelfsnap.app.ui.settings

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.shelfsnap.app.R
import com.shelfsnap.app.data.model.ReasoningModel
import com.shelfsnap.app.data.model.VisionModel
import com.twobits.billing.SubscriptionTier
import com.twobits.core.localmodels.LocalLlmModel
import com.twobits.core.localmodels.LocalModelAcquisition
import com.twobits.core.localmodels.LocalModelState
import com.twobits.design.TwoBitsSpacing
import com.twobits.design.components.AiNoKeyChip
import com.twobits.design.components.AiNoKeyWarning
import com.twobits.design.components.AiProManagedCard
import com.twobits.design.components.AiSectionCard
import com.twobits.design.components.AiSourceSegment
import com.twobits.design.components.CallBudgetCard
import com.twobits.design.components.CallBudgetEntry
import com.twobits.design.components.CollapsibleProviderRow
import com.twobits.design.components.CredentialRequirement
import com.twobits.design.components.LocalModelBackendInfo
import com.twobits.design.components.LocalModelPanel
import com.twobits.design.components.LocalModelPicker
import com.twobits.design.components.LocalModelStatus
import com.twobits.design.components.ModelRadioList
import com.twobits.design.components.ModelStorageSection
import com.twobits.design.components.SettingsRowDefaults
import com.twobits.design.components.SettingsSwitchRow
import com.twobits.design.components.TwoBitsTopAppBar
import com.twobits.design.twoBitsContentWidth
import com.twobits.localai.LocalBackendUiState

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
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()
    val activity = LocalContext.current as? Activity
    val hasPro = uiState.subscriptionTier is SubscriptionTier.Pro
    val snackbarHostState = remember { SnackbarHostState() }
    val searchSavedMessage = stringResource(R.string.search_settings_saved)
    var selectedTab by remember { mutableStateOf(0) }
    var importTarget by remember { mutableStateOf<LocalLlmModel?>(null) }
    val importLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            val model = importTarget
            importTarget = null
            if (uri != null && model != null) viewModel.importLlmModel(model, uri)
        }

    LaunchedEffect(uiState.isSearchSaved) {
        if (uiState.isSearchSaved) {
            snackbarHostState.showSnackbar(searchSavedMessage)
            viewModel.onSearchSavedShown()
        }
    }

    val orphanedFileDetails by viewModel.orphanedFileDetails.collectAsState()
    val installedFileDetails by viewModel.installedFileDetails.collectAsState()
    val llmBackends by viewModel.llmBackends.collectAsState()
    LaunchedEffect(selectedTab) {
        if (selectedTab == 1) {
            viewModel.refreshModelStorage()
            viewModel.refreshLlmBackends()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TwoBitsTopAppBar(
                title = "AI configuration",
                onNavigateBack = onBack,
            )
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding)) {
            TabRow(selectedTabIndex = selectedTab) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Configuration") })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Models") })
            }
            if (selectedTab == 1) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .wrapContentWidth(Alignment.CenterHorizontally)
                            .twoBitsContentWidth()
                            .padding(horizontal = TwoBitsSpacing.screenH, vertical = TwoBitsSpacing.screenV),
                ) {
                    LocalModelPanel(
                        sectionLabel = "On-device models",
                        sectionSubtitle =
                            "Models try the GPU first and stay on the CPU if it fails. " +
                                "The photo-reading part of a vision model always runs on the CPU.",
                        models = LocalLlmModel.entries.toList(),
                        backend = { model ->
                            llmBackends[model]?.toInfo(
                                onCheck = { viewModel.checkLlmBackend(model) },
                                onRetryGpu = { viewModel.retryLlmGpu(model) },
                            )
                        },
                        status = { (uiState.llmStates[it] ?: LocalModelState.Absent).toStatus() },
                        selected = uiState.selectedLlm,
                        onSelect = { viewModel.selectLlmModel(it) },
                        onPrimaryAction = { viewModel.downloadLlmModel(it) },
                        primaryActionLabel = "Download",
                        primaryActionIcon = Icons.Default.CloudDownload,
                        onDelete = { viewModel.deleteLlmModel(it) },
                        onImport = { model ->
                            importTarget = model
                            importLauncher.launch(arrayOf("application/octet-stream", "*/*"))
                        },
                        name = { it.displayName },
                        sizeLabel = { it.sizeLabel },
                        description = { it.description },
                        progressLabel = "Downloading",
                        huggingFaceUrl = { it.huggingFacePageUrl },
                        isImportOnly = { it.acquisition is LocalModelAcquisition.ImportFile },
                    )
                    Spacer(Modifier.height(12.dp))
                    ModelStorageSection(
                        storageDirPath = viewModel.storageDirPath,
                        installed = installedFileDetails,
                        orphaned = orphanedFileDetails,
                        onClearOrphaned = { viewModel.clearOrphanedStorage() },
                    )
                }
                return@Scaffold
            }
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .wrapContentWidth(Alignment.CenterHorizontally)
                        .twoBitsContentWidth()
                        .padding(horizontal = TwoBitsSpacing.screenH, vertical = TwoBitsSpacing.screenV),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                CredentialsSection(
                    uiState = uiState,
                    viewModel = viewModel,
                    hasPro = hasPro,
                    onUpgrade = { activity?.let { viewModel.startProPurchase(it) } },
                )

                val scheme = MaterialTheme.colorScheme
                CallBudgetCard(
                    // Market research is deliberately not a weighted entry here: it issues at
                    // least 6 search queries (PriceResearchService's core + structuredExtra query
                    // plan) plus page reads plus a synthesis call — PriceResearchService itself
                    // records the real total as queries.size + readAttempts + 1, routinely well
                    // into double digits. Any single fixed weight next to Vision/Listing's exact
                    // 1-call cost would misrepresent it as similarly small and precise, so its
                    // variable cost is covered in the footnote instead of a wrong number.
                    entries =
                        listOf(
                            CallBudgetEntry("Vision", 1, scheme.primary),
                            CallBudgetEntry("Listing", 1, scheme.onSurfaceVariant),
                        ),
                    footnote =
                        "Estimate per analyzed item for vision and listing generation. Market " +
                            "research issues several search queries plus page reads and a " +
                            "synthesis call, so its own cost varies by item and by which " +
                            "providers are enabled in Settings → Services.",
                )

                AiSectionCard(
                    icon = Icons.Default.ImageSearch,
                    title = "Vision — item identification",
                    chip = { if (uiState.visionSource == "byok" && uiState.editApiKey.isBlank()) AiNoKeyChip() },
                ) {
                    AiSourceSegment(
                        selected = uiState.visionSource,
                        hasPro = hasPro,
                        onChange = viewModel::onVisionSourceChange,
                    )
                    when (uiState.visionSource) {
                        "pro" -> {
                            AiProManagedCard(
                                description = "Managed vision API active — items analysed automatically.",
                            )
                        }

                        "byok" -> {
                            if (uiState.editApiKey.isBlank()) {
                                AiNoKeyWarning()
                            } else {
                                Text(
                                    "Vision model",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                ModelRadioList(
                                    models = VisionModel.entries.toList(),
                                    selected = uiState.visionModel,
                                    onSelect = viewModel::onVisionModelChange,
                                    name = { it.displayName },
                                    subtitle = { it.supportingText },
                                    costLabel = { it.costLabel },
                                )
                            }
                        }

                        else -> {
                            SharedModelNote("Uses the model chosen under On-device model below.")
                            if (uiState.selectedLlm?.visionCapable == false) {
                                Text(
                                    "The on-device model you picked can't read photos. Pick one marked for photos below.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            Text(
                                "Experimental: on-device vision's accuracy is unverified on this device.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                AiSectionCard(
                    icon = Icons.Default.AutoAwesome,
                    title = "Listing generation",
                    chip = { if (uiState.listingSource == "byok" && uiState.editApiKey.isBlank()) AiNoKeyChip() },
                ) {
                    AiSourceSegment(
                        selected = uiState.listingSource,
                        hasPro = hasPro,
                        onChange = viewModel::onListingSourceChange,
                    )
                    when (uiState.listingSource) {
                        "pro" -> {
                            AiProManagedCard(
                                description = "Managed listing API active — refined listing copy generated automatically.",
                            )
                        }

                        "byok" -> {
                            if (uiState.editApiKey.isBlank()) {
                                AiNoKeyWarning()
                            } else {
                                SharedModelNote("Uses the model chosen under Text model below.")
                            }
                        }

                        else -> {
                            SharedModelNote("Uses the model chosen under On-device model below.")
                        }
                    }
                }

                AiSectionCard(
                    icon = Icons.Default.Insights,
                    title = "Market research",
                    chip = { if (uiState.textSource == "byok" && uiState.editApiKey.isBlank()) AiNoKeyChip() },
                ) {
                    AiSourceSegment(
                        selected = uiState.textSource,
                        hasPro = hasPro,
                        onChange = viewModel::onTextSourceChange,
                    )
                    when (uiState.textSource) {
                        "pro" -> {
                            AiProManagedCard(
                                description = "Managed pricing & web search API active — no keys required.",
                            )
                            HorizontalDivider()
                            DeepResearchRow(
                                checked = uiState.deepResearch,
                                onCheckedChange = viewModel::onDeepResearchChange,
                                subtitle =
                                    "Checks each listing, searches again when results are thin and shows how it " +
                                        "priced the item. Uses one of your monthly deep checks.",
                            )
                        }

                        "local" -> {
                            SharedModelNote("Uses the model chosen under On-device model below.")
                            HorizontalDivider()
                            Text(
                                "Web search still runs through your configured providers (Settings → " +
                                    "Services) — the local model only writes up the price estimate " +
                                    "from those results; it can't search the web itself. Deep research " +
                                    "isn't available with on-device models yet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        else -> {
                            if (uiState.editApiKey.isBlank()) {
                                AiNoKeyWarning()
                            } else {
                                SharedModelNote("Uses the model chosen under Text model below.")
                            }
                            HorizontalDivider()
                            DeepResearchRow(
                                checked = uiState.deepResearch,
                                onCheckedChange = viewModel::onDeepResearchChange,
                                subtitle =
                                    "Checks each listing, searches again when results are thin and shows how it " +
                                        "priced the item. About 2 to 5 cents of your OpenAI and search credit per run.",
                            )
                            HorizontalDivider()
                            Text(
                                "Web search providers, their keys, and which are enabled now live in " +
                                    "Settings → Services.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // Listing generation and market research share one OpenAI model setting, and every
                // on-device job shares one on-device model, so each is chosen once here instead of
                // repeating the same picker inside each job's card.
                val usesOwnKeyText = uiState.listingSource == "byok" || uiState.textSource == "byok"
                if (usesOwnKeyText && uiState.editApiKey.isNotBlank()) {
                    AiSectionCard(icon = Icons.Default.AutoAwesome, title = "Text model") {
                        Text(
                            "Used by listing generation and market research with your own key.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        ModelRadioList(
                            models = ReasoningModel.entries.toList(),
                            selected = uiState.reasoningModel,
                            onSelect = viewModel::onReasoningModelChange,
                            name = { it.displayName },
                            subtitle = { it.supportingText },
                            costLabel = { it.costLabel },
                        )
                    }
                }
                val localSources = listOf(uiState.visionSource, uiState.listingSource, uiState.textSource)
                if (localSources.any { it == "local" }) {
                    AiSectionCard(icon = Icons.Default.Memory, title = "On-device model") {
                        Text(
                            "Used by every job set to Local above. Models marked for photos can also identify items.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        LocalModelPicker(
                            models = LocalLlmModel.entries.toList(),
                            status = { (uiState.llmStates[it] ?: LocalModelState.Absent).toStatus() },
                            selected = uiState.selectedLlm,
                            onSelect = { viewModel.selectLlmModel(it) },
                            name = { model -> if (model.visionCapable) "${model.displayName} (photos)" else model.displayName },
                            sizeLabel = { it.sizeLabel },
                            onManageModels = { selectedTab = 1 },
                        )
                    }
                }

                AiSectionCard(icon = Icons.Default.Insights, title = "Analysis") {
                    SettingsSwitchRow(
                        contentPadding = SettingsRowDefaults.insetContentPadding,
                        title = "AI condition detection",
                        subtitle = "Automatically assess item condition from photos",
                        checked = uiState.aiConditionDetection,
                        onCheckedChange = viewModel::onAiConditionDetectionChange,
                    )
                    HorizontalDivider()
                    SettingsSwitchRow(
                        contentPadding = SettingsRowDefaults.insetContentPadding,
                        title = "Auto price estimate",
                        subtitle = "Generate a resale price estimate when analyzing items",
                        checked = uiState.autoPriceEstimate,
                        onCheckedChange = viewModel::onAutoPriceEstimateChange,
                    )
                    HorizontalDivider()
                    SettingsSwitchRow(
                        contentPadding = SettingsRowDefaults.insetContentPadding,
                        title = "Multi-photo analysis",
                        subtitle = "Use all captured photos for richer item identification",
                        checked = uiState.multiPhotoAnalysis,
                        onCheckedChange = viewModel::onMultiPhotoAnalysisChange,
                    )
                }
            }
        }
    }
}

/** All BYOK keys for Shelf Snap, grouped at the top like PriceDrop's credentials section. */
@Composable
private fun CredentialsSection(
    uiState: SettingsUiState,
    viewModel: SettingsViewModel,
    hasPro: Boolean,
    onUpgrade: () -> Unit,
) {
    AiSectionCard(icon = Icons.Filled.VpnKey, title = "Credentials") {
        if (hasPro) {
            Text(
                text = "Shelf Snap Pro active — managed keys are used automatically. The keys below are optional (BYOK).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Upgrade to Shelf Snap Pro for managed keys — no setup needed.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = onUpgrade) { Text("Upgrade") }
            }
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                Icons.Filled.VpnKey,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(11.dp),
            )
            Text(
                text = "BYOK · YOUR KEYS",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        CollapsibleProviderRow(
            icon = { Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp)) },
            title = "OpenAI",
            summary = "Required for vision, listing, and market research",
            description =
                "Required for every AI feature — vision item ID, listing generation, and market " +
                    "research synthesis all fail without it. The web search services (Settings → " +
                    "Services) only affect how well-grounded market research is; they can't " +
                    "substitute for this key.",
            maskedKey = maskKey(uiState.savedApiKey),
            isKeyValid = uiState.isKeyVerified,
            isValidating = uiState.isVerifyingKey,
            validationMessage =
                when {
                    uiState.isVerifyingKey -> "Checking connection…"
                    uiState.isKeyVerified == true -> "Connected to OpenAI"
                    uiState.isKeyVerified == false -> uiState.keyVerifyError ?: "Connection failed"
                    uiState.isKeyInvalid -> "Invalid API key format"
                    else -> null
                },
            apiKey = uiState.editApiKey,
            onApiKeyChange = viewModel::onApiKeyChange,
            onSave = viewModel::save,
            onTest = viewModel::testApiKey,
            onClear = viewModel::clearApiKey,
            signupUrl = "https://platform.openai.com/api-keys",
            requirement = CredentialRequirement.REQUIRED,
        )
    }
}

private fun maskKey(key: String): String? =
    when {
        key.length > 8 -> "${key.take(4)}${"•".repeat(7)}${key.takeLast(4)}"
        key.isNotBlank() -> "••••"
        else -> null
    }

/** The opt-in switch for the tool-using price agent, off by default while it's in beta. */
@Composable
private fun DeepResearchRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String,
) {
    SettingsSwitchRow(
        contentPadding = SettingsRowDefaults.insetContentPadding,
        title = "Deep research (beta)",
        subtitle = subtitle,
        checked = checked,
        onCheckedChange = onCheckedChange,
    )
}

/** One line in a job's card that points to the shared model setting instead of repeating it. */
@Composable
private fun SharedModelNote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
