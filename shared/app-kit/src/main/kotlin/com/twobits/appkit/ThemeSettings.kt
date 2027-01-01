package com.twobits.appkit

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.twobits.design.ThemeMode
import com.twobits.items.ui.AppAccent
import com.twobits.items.ui.TwoBitsAppTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** App-wide choices the kit keeps: light or dark, and whether onboarding was seen. */
class AppKitSettings(
    private val dataStore: DataStore<Preferences>,
) {
    val themeMode: Flow<ThemeMode> =
        dataStore.data.map { prefs -> ThemeMode.entries.firstOrNull { it.name == prefs[THEME] } ?: ThemeMode.SYSTEM }

    val onboarded: Flow<Boolean> = dataStore.data.map { it[ONBOARDED] == true }

    suspend fun setThemeMode(mode: ThemeMode) = dataStore.edit { it[THEME] = mode.name }

    suspend fun setOnboarded() = dataStore.edit { it[ONBOARDED] = true }

    private companion object {
        val THEME = stringPreferencesKey("appkit_theme_mode")
        val ONBOARDED = booleanPreferencesKey("appkit_onboarded")
    }
}

/** The family theme in an app's accent, following the light or dark choice in settings. */
@Composable
fun AppKitTheme(
    accent: AppAccent,
    mode: ThemeMode,
    content: @Composable () -> Unit,
) {
    val dark =
        when (mode) {
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
            ThemeMode.SYSTEM -> isSystemInDarkTheme()
        }
    TwoBitsAppTheme(accent, dark, content)
}
