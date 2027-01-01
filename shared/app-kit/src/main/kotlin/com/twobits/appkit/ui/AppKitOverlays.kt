package com.twobits.appkit.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.twobits.appkit.AppKitSettings
import com.twobits.appkit.AppProfile
import com.twobits.debuglogui.CrashWarningDialog
import com.twobits.debuglogui.CrashWarningViewModel
import com.twobits.design.ThemeMode
import com.twobits.design.components.AppWhatsNewDialog
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AppShellViewModel
    @Inject
    constructor(
        val profile: AppProfile,
        private val settings: AppKitSettings,
    ) : ViewModel() {
        val themeMode: StateFlow<ThemeMode> = settings.themeMode.stateIn(viewModelScope, SharingStarted.Eagerly, ThemeMode.SYSTEM)

        /** Null until read, so onboarding doesn't flash on launch. */
        val onboarded: StateFlow<Boolean?> = settings.onboarded.stateIn(viewModelScope, SharingStarted.Eagerly, null)

        fun finishOnboarding() = viewModelScope.launch { settings.setOnboarded() }
    }

/**
 * What every app shows over its screens: the What's New popup after an update, and the warning
 * when the app closed in the middle of an on-device AI job last time.
 */
@Composable
fun AppKitOverlays(
    onOpenWhatsNew: () -> Unit,
    onOpenDebugLog: () -> Unit,
    whatsNew: WhatsNewPopupViewModel = hiltViewModel(),
    crash: CrashWarningViewModel = hiltViewModel(),
    shell: AppShellViewModel = hiltViewModel(),
) {
    val popup by whatsNew.state.collectAsStateWithLifecycle()
    val stale by crash.staleStartWarning.collectAsStateWithLifecycle()
    val onboarded by shell.onboarded.collectAsStateWithLifecycle()
    if (onboarded == true && popup.isVisible) {
        AppWhatsNewDialog(
            title = popup.title,
            categories = popup.categories,
            confirmLabel = popup.confirmLabel,
            onDismiss = { whatsNew.dismiss() },
            onViewHistory = {
                whatsNew.dismiss()
                onOpenWhatsNew()
            },
        )
    }
    stale?.let { entry ->
        CrashWarningDialog(
            appName = shell.profile.appName,
            opLabel = entry.op.orEmpty().removeSuffix("-start"),
            likelyCause = shell.profile.crashCause,
            onViewDebugLog = {
                crash.dismiss()
                onOpenDebugLog()
            },
            onDismiss = crash::dismiss,
        )
    }
}

/** The first-run pages from the app's profile; Skip or Get started finishes them. */
@Composable
fun OnboardingScreen(
    onDone: () -> Unit,
    viewModel: AppShellViewModel = hiltViewModel(),
) {
    val pages = viewModel.profile.onboarding.ifEmpty { listOf(viewModel.profile.appName to "") }
    var page by rememberSaveable { mutableIntStateOf(0) }
    val finish = {
        viewModel.finishOnboarding()
        onDone()
    }
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = finish) { Text("Skip") }
        }
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(pages[page].first, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Text(pages[page].second, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${page + 1} of ${pages.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            Button(onClick = { if (page < pages.lastIndex) page++ else finish() }, modifier = Modifier.fillMaxWidth()) {
                Text(if (page < pages.lastIndex) "Next" else "Get started")
            }
        }
    }
}
