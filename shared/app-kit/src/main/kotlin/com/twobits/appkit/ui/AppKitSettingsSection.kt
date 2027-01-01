package com.twobits.appkit.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.MaterialTheme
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
import com.twobits.appkit.AppKitSettings
import com.twobits.appkit.AppProfile
import com.twobits.billing.BillingManager
import com.twobits.billing.PurchaseDelegate
import com.twobits.billing.SubscriptionTier
import com.twobits.design.ThemeMode
import com.twobits.design.components.SettingsAppInfoSection
import com.twobits.design.components.SettingsEntryCard
import com.twobits.design.components.SettingsProStatusCard
import com.twobits.design.components.ThemeModePicker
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
 * The settings every TwoBits app has, for the top or bottom of an app's settings screen: the Pro
 * card, AI settings, light or dark, and About (What's New, the debug log, privacy and terms).
 */
@Composable
fun AppKitSettingsSection(
    onOpenPro: () -> Unit,
    onOpenAiSettings: () -> Unit,
    onOpenWhatsNew: () -> Unit,
    onOpenDebugLog: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: KitSettingsViewModel = hiltViewModel(),
) {
    val hasPro by viewModel.hasPro.collectAsStateWithLifecycle()
    val theme by viewModel.themeMode.collectAsStateWithLifecycle()
    val purchasing by viewModel.isPurchasing.collectAsStateWithLifecycle()
    val error by viewModel.purchaseError.collectAsStateWithLifecycle()
    val profile = viewModel.profile
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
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
        Text("Appearance", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        ThemeModePicker(selected = theme, onSelect = viewModel::setTheme)
        SettingsAppInfoSection(
            versionLabel = "${profile.appName} ${viewModel.versionName}",
            onWhatsNew = onOpenWhatsNew,
            onDebugLog = onOpenDebugLog,
        )
    }
}
