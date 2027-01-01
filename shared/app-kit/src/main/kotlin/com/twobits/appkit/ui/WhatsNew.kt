package com.twobits.appkit.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.pm.PackageInfoCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.twobits.common.ReleaseNotesParser
import com.twobits.design.components.WhatsNewPopupCoordinator
import com.twobits.design.components.WhatsNewPopupState
import com.twobits.design.components.WhatsNewScreenLayout
import com.twobits.design.components.toWhatsNewRelease
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The app's CHANGELOG.md, which every app's build copies into its assets. */
internal fun changelogText(context: Context): String? =
    runCatching {
        context.assets
            .open("CHANGELOG.md")
            .bufferedReader()
            .use { it.readText() }
    }.getOrNull()

@HiltViewModel
class WhatsNewPopupViewModel
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val dataStore: DataStore<Preferences>,
    ) : ViewModel() {
        private val _state = MutableStateFlow(WhatsNewPopupState())
        val state: StateFlow<WhatsNewPopupState> = _state.asStateFlow()
        private var versionCode = 0L

        private val coordinator =
            WhatsNewPopupCoordinator(
                loadChangelogText = { changelogText(context) },
                readLastSeenVersionCode = { dataStore.data.map { it[LAST_SEEN] ?: 0L }.first() },
                writeLastSeenVersionCode = { code -> dataStore.edit { it[LAST_SEEN] = code } },
            )

        init {
            viewModelScope.launch {
                val info = context.packageManager.getPackageInfo(context.packageName, 0)
                versionCode = PackageInfoCompat.getLongVersionCode(info)
                _state.value = coordinator.computeInitialState(currentVersionCode = versionCode, versionName = info.versionName.orEmpty())
            }
        }

        fun dismiss() =
            viewModelScope.launch {
                coordinator.dismiss(versionCode)
                _state.value = _state.value.copy(isVisible = false)
            }

        private companion object {
            val LAST_SEEN = longPreferencesKey("whats_new_last_seen_version_code")
        }
    }

/** Every release's notes, newest first. */
@Composable
fun WhatsNewScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val releases =
        remember {
            ReleaseNotesParser
                .parseReleaseHistory(changelogText(context).orEmpty())
                .mapIndexed { index, notes -> notes.toWhatsNewRelease(isLatest = index == 0) }
                .filter { it.categories.isNotEmpty() }
        }
    WhatsNewScreenLayout(title = "What's New", releases = releases, onBack = onBack)
}
