package com.twobits.pricedrop.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.twobits.core.pro.ExecutionMode
import com.twobits.design.TwoBitsSpacing
import com.twobits.design.components.AiSectionCard
import com.twobits.design.components.ProviderToggleRow
import com.twobits.design.components.TwoBitsTopAppBar
import com.twobits.design.twoBitsContentWidth
import com.twobits.pricedrop.data.provider.AiFeature
import com.twobits.pricedrop.data.provider.PriceDropProvider

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServicesScreen(
    onNavigateBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val providerStates by viewModel.providerStates.collectAsState()
    val featureStates by viewModel.featureStates.collectAsState()

    Scaffold(
        topBar = {
            TwoBitsTopAppBar(title = "Services", onNavigateBack = onNavigateBack)
        },
    ) { padding ->
        LazyColumn(
            modifier =
                Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .wrapContentWidth(Alignment.CenterHorizontally)
                    .twoBitsContentWidth(),
            contentPadding = PaddingValues(horizontal = TwoBitsSpacing.screenH, vertical = TwoBitsSpacing.screenV),
            verticalArrangement = Arrangement.spacedBy(TwoBitsSpacing.screenV),
        ) {
            item {
                AiSectionCard(icon = Icons.Default.Public, title = "Search, shopping & page reading") {
                    Text(
                        text =
                            "Search, product-matching, and page-reading providers used for keyword search, " +
                                "URL-paste, and Amazon-specific enrichment. OpenAI is managed separately in " +
                                "AI configuration → Credentials.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                    PriceDropProvider.entries.filterNot { it.isAiModelProvider() }.forEach { provider ->
                        val state = providerStates[provider] ?: ProviderState(ExecutionMode.PRO, "")
                        // A saved key, tested or not: a key that hasn't been tested is still used.
                        val hasKey = state.key.isNotBlank()

                        // Rainforest is deliberately excluded even though it's PRICE_CHECK's sole
                        // provider: PriceDropApiClient.price()/history()/barcode() and
                        // ProviderRegistry.rainforestIfEnabled() both route purely off Rainforest's
                        // provider MODE, never this per-feature enabled-providers set — showing a
                        // toggle here would tell the user it stops billed Rainforest calls when it
                        // does nothing at all. "Always on while a key is saved" is covered in its
                        // own description instead (see PriceDropProvider.RAINFOREST).
                        val servedFeatures =
                            AiFeature.entries.filter { provider in it.providers && provider != PriceDropProvider.RAINFOREST }
                        val singleFeature = servedFeatures.singleOrNull()
                        ProviderCredentialItem(
                            provider = provider,
                            state = state,
                            viewModel = viewModel,
                            // One job: the switch sits on the row itself. Several jobs (Jina serves
                            // search and Ask): one switch per job inside the row.
                            enabled = singleFeature?.let { f -> featureStates[f]?.enabledProviders?.contains(provider.key) ?: true } ?: false,
                            onEnabledChange = singleFeature?.let { f -> { on -> viewModel.setFeatureProviderEnabled(f, provider.key, on) } },
                            belowFields =
                                if (servedFeatures.size < 2) {
                                    null
                                } else {
                                    {
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            servedFeatures.forEach { feature ->
                                                val enabled =
                                                    featureStates[feature]?.enabledProviders?.contains(provider.key) ?: true
                                                ProviderToggleRow(
                                                    name = feature.label,
                                                    icon = provider.icon(),
                                                    hasKey = hasKey,
                                                    enabled = enabled,
                                                    onEnabledChange = { on -> viewModel.setFeatureProviderEnabled(feature, provider.key, on) },
                                                    note = "Used for ${feature.label.lowercase()} when on",
                                                )
                                            }
                                        }
                                    }
                                },
                        )
                    }

                    // Only worth showing once there's an actual choice — with no validated
                    // Firecrawl key, Jina is the sole reader anyway (today's behavior, unchanged).
                    if (providerStates[PriceDropProvider.FIRECRAWL]?.isKeyValid == true) {
                        val pageReaderProvider by viewModel.pageReaderProvider.collectAsState()
                        PageReaderPicker(
                            selected = pageReaderProvider,
                            onSelect = viewModel::setPageReaderProvider,
                        )
                    }
                }
            }
        }
    }
}

/** Which backend reads a pasted product URL's page content — separate from the credential rows
 *  above, since reading a page and holding its key are different concerns. */
@Composable
private fun PageReaderPicker(
    selected: PriceDropProvider,
    onSelect: (PriceDropProvider) -> Unit,
) {
    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
        Text("Page reader", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            listOf(PriceDropProvider.WEB_SEARCH, PriceDropProvider.FIRECRAWL).forEach { provider ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(end = 16.dp),
                ) {
                    RadioButton(selected = selected == provider, onClick = { onSelect(provider) })
                    Text(provider.displayName, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
