package com.twobits.design.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp

/**
 * The Settings-screen "About" section shared by all three apps: version line, a What's New row,
 * a Debug log row, Privacy policy, Terms of use and Licences rows, and an optional Contact support
 * rows. Built on [AppSectionLabel]/[AppSectionCard]/
 * [SettingsRow] (which previously had zero call sites anywhere) instead of each app hand-rolling
 * its own.
 *
 * The debug log row lives here — in main Settings, next to version/privacy — rather than under
 * AI configuration: a crash isn't an AI feature's problem to surface, and burying it inside an
 * AI-specific screen means anyone hunting for it after a crash won't think to look there. It
 * merges what used to be two separate screens (crash log, AI call log) into one chronological
 * timeline, so cause and effect between them can actually be seen together.
 */
@Composable
fun SettingsAppInfoSection(
    versionLabel: String,
    onWhatsNew: () -> Unit,
    onDebugLog: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    title: String = "About",
    whatsNewSubtitle: String = "Recent changes & release notes",
    debugLogSubtitle: String = "Crashes, AI calls, and service calls — captured automatically",
    privacyUrl: String = TWOBITS_PRIVACY_URL,
    privacySubtitle: String = "punassuming.github.io/twobits/privacy",
    termsUrl: String = TWOBITS_TERMS_URL,
    licencesUrl: String? = TWOBITS_LICENCES_URL,
    supportEmail: String? = null,
) {
    val uriHandler = LocalUriHandler.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AppSectionLabel(title, Icons.Filled.Info, Modifier.padding(start = 4.dp))
        AppSectionCard(
            contentPadding = PaddingValues(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            Text(
                text = versionLabel,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            HorizontalDivider()
            SettingsRow(
                title = "What's new",
                subtitle = whatsNewSubtitle,
                trailing = {
                    Icon(
                        Icons.Filled.NewReleases,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                },
                onClick = onWhatsNew,
            )
            HorizontalDivider()
            SettingsRow(
                title = "Debug log",
                subtitle = debugLogSubtitle,
                trailing = {
                    Icon(
                        Icons.Filled.BugReport,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                onClick = onDebugLog,
            )
            HorizontalDivider()
            SettingsRow(
                title = "Privacy policy",
                subtitle = privacySubtitle,
                trailing = {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                onClick = { runCatching { uriHandler.openUri(privacyUrl) } },
            )
            HorizontalDivider()
            SettingsRow(
                title = "Terms of use",
                subtitle = "Subscriptions, refunds and AI output",
                trailing = {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                onClick = { runCatching { uriHandler.openUri(termsUrl) } },
            )
            if (licencesUrl != null) {
                HorizontalDivider()
                SettingsRow(
                    title = "Licences",
                    subtitle = "On-device models and open-source software",
                    trailing = {
                        Icon(
                            Icons.Filled.Gavel,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    onClick = { runCatching { uriHandler.openUri(licencesUrl) } },
                )
            }
            if (!supportEmail.isNullOrBlank()) {
                HorizontalDivider()
                SettingsRow(
                    title = "Contact support",
                    subtitle = supportEmail,
                    trailing = {
                        Icon(
                            Icons.Filled.Email,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    onClick = { runCatching { uriHandler.openUri("mailto:$supportEmail") } },
                )
            }
        }
    }
}
