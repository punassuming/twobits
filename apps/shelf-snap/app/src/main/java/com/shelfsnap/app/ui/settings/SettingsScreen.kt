package com.shelfsnap.app.ui.settings

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.shelfsnap.app.BuildConfig
import com.shelfsnap.app.R
import com.shelfsnap.app.data.pro.ShelfSnapPlan
import com.twobits.billing.SubscriptionTier
import com.twobits.design.TwoBitsSpacing
import com.twobits.design.components.AppLabeledSectionCard
import com.twobits.design.components.SettingsAppInfoSection
import com.twobits.design.components.SettingsEntryCard
import com.twobits.design.components.SettingsProStatusCard
import com.twobits.design.components.SettingsSwitchRow
import com.twobits.design.components.ThemeModePicker
import com.twobits.design.components.TwoBitsTopAppBar
import com.twobits.design.twoBitsContentWidth

@Composable
fun SettingsScreen(
    onBack: (() -> Unit)? = null,
    onWhatsNew: () -> Unit = {},
    onAiConfig: () -> Unit = {},
    onNavigateToServices: () -> Unit = {},
    onNavigateToPro: () -> Unit = {},
    onNavigateToDebugLog: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()
    val storePricing by viewModel.storePricing.collectAsState()
    val themeMode by viewModel.themeMode.collectAsState()
    val activity = LocalContext.current as? Activity

    Scaffold(
        topBar = {
            TwoBitsTopAppBar(
                title = stringResource(R.string.settings),
                onNavigateBack = onBack,
            )
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .wrapContentWidth(Alignment.CenterHorizontally)
                    .twoBitsContentWidth()
                    .padding(horizontal = TwoBitsSpacing.screenH, vertical = TwoBitsSpacing.screenV),
            verticalArrangement = Arrangement.spacedBy(TwoBitsSpacing.screenV),
        ) {
            SettingsProStatusCard(
                appName = "Shelf Snap",
                isPro = uiState.subscriptionTier is SubscriptionTier.Pro,
                upgradeLabel = (storePricing ?: ShelfSnapPlan.plan.pricing).upgradeLabel,
                upgradeDescription = "Skip the API key — Pro includes managed OpenAI access so vision analysis and price research work out of the box.",
                activeDescription = "You have Pro. Managed API keys are active — no personal key required.",
                isPurchasing = uiState.isPurchasing,
                purchaseError = uiState.purchaseError,
                onUpgrade = { activity?.let { viewModel.startProPurchase(it) } },
                onRestore = viewModel::restorePurchases,
                onDismissError = viewModel::dismissPurchaseError,
                onDetails = onNavigateToPro,
            )

            SettingsEntryCard(
                icon = Icons.Default.AutoAwesome,
                title = "AI configuration",
                subtitle = "Vision model · pricing · web search · local models · API key",
                onClick = onAiConfig,
            )

            SettingsEntryCard(
                icon = Icons.Default.Public,
                title = "Services",
                subtitle = "Web search providers used by market research",
                onClick = onNavigateToServices,
                accentColor = MaterialTheme.colorScheme.secondary,
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
            )

            // ── Capture & storage ──────────────────────────────────────────
            AppLabeledSectionCard(
                icon = Icons.Default.PhotoCamera,
                title = stringResource(R.string.capture_storage_section),
                // SettingsSwitchRow pads itself horizontally; the storage card below matches it.
                contentPadding = PaddingValues(vertical = TwoBitsSpacing.half),
            ) {
                SettingsSwitchRow(
                    title = stringResource(R.string.auto_analyze_title),
                    subtitle = stringResource(R.string.auto_analyze_subtitle),
                    checked = uiState.autoAnalyze,
                    onCheckedChange = viewModel::onAutoAnalyzeChange,
                )
                StorageBreakdownCard(
                    storage = uiState.storage,
                    modifier = Modifier.padding(start = TwoBitsSpacing.card, end = TwoBitsSpacing.card, bottom = TwoBitsSpacing.item),
                )
            }

            // ── Appearance ─────────────────────────────────────────────────
            AppLabeledSectionCard(
                icon = Icons.Default.Palette,
                title = stringResource(R.string.appearance_section),
            ) {
                Text(
                    text = stringResource(R.string.theme_title),
                    style = MaterialTheme.typography.bodyLarge,
                )
                ThemeModePicker(
                    selected = themeMode,
                    onSelect = viewModel::onThemeModeChange,
                )
            }

            // ── About ──────────────────────────────────────────────────────
            SettingsAppInfoSection(
                versionLabel = stringResource(R.string.about_version, BuildConfig.VERSION_NAME),
                subtitle = stringResource(R.string.about_privacy),
                onWhatsNew = onWhatsNew,
                onDebugLog = onNavigateToDebugLog,
            )
        }
    }
}

@Composable
private fun StorageBreakdownCard(
    storage: StorageInfo,
    modifier: Modifier = Modifier,
) {
    val total = storage.totalBytes.coerceAtLeast(1L)
    val photoFraction = (storage.photosBytes.toFloat() / total).coerceIn(0f, 1f)
    val dbFraction = (storage.dbBytes.toFloat() / total).coerceIn(0f, 1f - photoFraction)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.storage_usage),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
        // Two segments (photos, database) instead of LinearProgressIndicator's single fraction —
        // the remaining space (neither segment) stays the track color, same as an unfilled
        // progress bar.
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            if (photoFraction > 0f) {
                Box(
                    modifier =
                        Modifier
                            .weight(photoFraction)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.primary),
                )
            }
            if (dbFraction > 0f) {
                Box(
                    modifier =
                        Modifier
                            .weight(dbFraction)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.tertiary),
                )
            }
            val remaining = (1f - photoFraction - dbFraction).coerceAtLeast(0f)
            if (remaining > 0f) {
                Box(modifier = Modifier.weight(remaining).fillMaxHeight())
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.storage_photos) + " · " + formatBytes(storage.photosBytes),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.storage_database) + " · " + formatBytes(storage.dbBytes),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = stringResource(R.string.storage_total, formatBytes(storage.totalBytes)),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** Formats a byte count as a compact human-readable size (B/KB/MB/GB). */
private fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble() / 1024
    var unitIndex = 0
    while (value >= 1024 && unitIndex < units.size - 1) {
        value /= 1024
        unitIndex++
    }
    return "%.1f %s".format(value, units[unitIndex])
}
