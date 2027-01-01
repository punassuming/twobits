package com.twobits.appkit.ui

import android.app.Activity
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.twobits.appkit.AppProfile
import com.twobits.billing.BillingManager
import com.twobits.billing.PurchaseDelegate
import com.twobits.billing.SubscriptionTier
import com.twobits.core.pro.ProPricing
import com.twobits.design.components.ProScreenActions
import com.twobits.design.components.ProScreenContent
import com.twobits.design.components.ProScreenPricing
import com.twobits.design.components.ProScreenScaffold
import com.twobits.design.components.ProScreenState
import com.twobits.design.components.ProUsageMetric
import com.twobits.design.components.ProWhyItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ProViewModel
    @Inject
    constructor(
        val profile: AppProfile,
        private val billing: BillingManager,
    ) : ViewModel() {
        private val delegate = PurchaseDelegate(billing, viewModelScope)
        val hasPro: StateFlow<Boolean> = billing.subscriptionTier.map { it == SubscriptionTier.Pro }.stateIn(viewModelScope, SharingStarted.Eagerly, false)
        val isPurchasing = delegate.isPurchasing
        val purchaseError = delegate.purchaseError
        val storePricing: StateFlow<ProPricing?> = delegate.storePricing

        fun load() {
            delegate.loadStorePrices()
            viewModelScope.launch { billing.refreshStatus() }
        }

        fun purchase(
            activity: Activity,
            plan: String,
        ) = delegate.startPurchase(activity, plan)

        fun restore() = delegate.restore()

        fun dismissError() = delegate.dismissError()
    }

/** The app's Pro screen, from its plan and Pro copy, on the shared Pro layout. */
@Composable
fun ProScreen(
    onBack: () -> Unit,
    onOpenAiSettings: () -> Unit,
    viewModel: ProViewModel = hiltViewModel(),
) {
    val hasPro by viewModel.hasPro.collectAsStateWithLifecycle()
    val purchasing by viewModel.isPurchasing.collectAsStateWithLifecycle()
    val error by viewModel.purchaseError.collectAsStateWithLifecycle()
    val storePricing by viewModel.storePricing.collectAsStateWithLifecycle()
    val activity = LocalContext.current as? Activity
    LaunchedEffect(Unit) { viewModel.load() }
    val pricing = storePricing ?: viewModel.profile.plan.pricing
    ProScreenScaffold(
        content = remember(pricing) { proContent(viewModel.profile, pricing) },
        state = ProScreenState(hasPro = hasPro, isPurchasing = purchasing, purchaseError = error),
        actions =
            ProScreenActions(
                onNavigateBack = onBack,
                onUpgrade = { plan -> activity?.let { viewModel.purchase(it, plan) } },
                onRestore = viewModel::restore,
                onDismissError = viewModel::dismissError,
                onConfigureByok = onOpenAiSettings,
            ),
    )
}

internal fun proContent(
    profile: AppProfile,
    pricing: ProPricing,
): ProScreenContent =
    ProScreenContent(
        appName = profile.appName,
        pricing =
            ProScreenPricing(
                monthlyPrice = pricing.monthlyPrice,
                monthlyLabel = pricing.monthlyLabel,
                annualLabel = pricing.annualLabel,
                annualNote = pricing.annualNote,
                monthlySpendCapUsd = profile.plan.monthlySpendCapUsd,
            ),
        infraNote = profile.proCopy.infraNote,
        spendCapNote = profile.proCopy.spendCapNote,
        tryItFeatures = profile.proCopy.tryItFeatures,
        proFeatures = profile.proCopy.proFeatures,
        byokFeatures = listOf("All features", "Your own API key", "Or free on-device AI", "No monthly cap"),
        usageMetrics =
            profile.plan.features.mapNotNull { feature ->
                feature.usageCounter?.let { ProUsageMetric(feature.label, null, it.monthlyLimit, it.unitLabel, Icons.Default.AutoAwesome) }
            },
        whyPro = profile.proCopy.whyPro.map { ProWhyItem(Icons.Default.CheckCircle, it) },
    )
