package com.twobits.appkit.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.twobits.appkit.AppKitSettings
import com.twobits.appkit.AppProfile
import com.twobits.billing.BillingManager
import com.twobits.billing.PurchaseDelegate
import com.twobits.billing.SubscriptionTier
import com.twobits.design.ThemeMode
import com.twobits.design.TwoBitsSpacing
import com.twobits.design.components.AppLabeledSectionCard
import com.twobits.design.components.SettingsAppInfoSection
import com.twobits.design.components.SettingsEntryCard
import com.twobits.design.components.SettingsProStatusCard
import com.twobits.design.components.ThemeModePicker
import com.twobits.design.components.TwoBitsTopAppBar
import com.twobits.design.twoBitsContentWidth
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class KitSettingsViewModel
    @Inject
    constructor(
        @ApplicationContext context: Context,
        val profile: AppProfile,
        private val settings: AppKitSettings,
        private val billing: BillingManager,
    ) : ViewModel() {
        private val delegate = PurchaseDelegate(billing, viewModelScope)
        val hasPro: StateFlow<Boolean> = billing.subscriptionTier.map { it == SubscriptionTier.Pro }.stateIn(viewModelScope, SharingStarted.Eagerly, false)
        val themeMode: StateFlow<ThemeMode> = settings.themeMode.stateIn(viewModelScope, SharingStarted.Eagerly, ThemeMode.SYSTEM)
        val isPurchasing = delegate.isPurchasing
        val purchaseError = delegate.purchaseError
        val versionName: String = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()

        init {
            viewModelScope.launch { billing.refreshStatus() }
        }

        fun setTheme(mode: ThemeMode) = viewModelScope.launch { settings.setThemeMode(mode) }

        fun restore() = delegate.restore()

        fun dismissError() = delegate.dismissError()
    }

/**
 * The settings screen of an app built on the kit, in the family's order: the Pro card, AI
 * settings, the app's own entries and sections, Appearance, then About (What's New, the debug log,
 * privacy and terms). [onBack] is null when Settings is a bottom-bar tab.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KitSettingsScreen(
    onOpenPro: () -> Unit,
    onOpenAiSettings: () -> Unit,
    onOpenWhatsNew: () -> Unit,
    onOpenDebugLog: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    viewModel: KitSettingsViewModel = hiltViewModel(),
    appContent: @Composable ColumnScope.() -> Unit = {},
) {
    val hasPro by viewModel.hasPro.collectAsStateWithLifecycle()
    val theme by viewModel.themeMode.collectAsStateWithLifecycle()
    val purchasing by viewModel.isPurchasing.collectAsStateWithLifecycle()
    val error by viewModel.purchaseError.collectAsStateWithLifecycle()
    val profile = viewModel.profile
    Scaffold(
        modifier = modifier,
        topBar = { TwoBitsTopAppBar(title = "Settings", onNavigateBack = onBack) },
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
                appName = profile.appName,
                isPro = hasPro,
                upgradeLabel = profile.plan.pricing.upgradeLabel,
                upgradeDescription = "AI without your own key, within a monthly allowance.",
                activeDescription = "${profile.appName} Pro is active.",
                isPurchasing = purchasing,
                purchaseError = error,
                onUpgrade = onOpenPro,
                onRestore = viewModel::restore,
                onDismissError = viewModel::dismissError,
                onDetails = onOpenPro,
            )
            SettingsEntryCard(
                icon = Icons.Default.AutoAwesome,
                title = "AI settings",
                subtitle = "Your key, where each job runs, and on-device models",
                onClick = onOpenAiSettings,
            )
            appContent()
            AppLabeledSectionCard(icon = Icons.Default.Palette, title = "Appearance") {
                Text("Theme", style = MaterialTheme.typography.bodyLarge)
                ThemeModePicker(selected = theme, onSelect = viewModel::setTheme)
            }
            SettingsAppInfoSection(
                versionLabel = "${profile.appName} ${viewModel.versionName}",
                onWhatsNew = onOpenWhatsNew,
                onDebugLog = onOpenDebugLog,
            )
        }
    }
}

/** A titled block of text for an app's own settings, such as Given's tax rules, in the family card. */
@Composable
fun KitSettingsNote(
    title: String,
    icon: ImageVector,
    body: String,
    modifier: Modifier = Modifier,
    footnote: String? = null,
    extra: @Composable ColumnScope.() -> Unit = {},
) {
    AppLabeledSectionCard(title = title, icon = icon, modifier = modifier) {
        Text(body, style = MaterialTheme.typography.bodyMedium)
        footnote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        extra()
    }
}
