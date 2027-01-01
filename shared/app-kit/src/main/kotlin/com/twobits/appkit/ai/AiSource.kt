package com.twobits.appkit.ai

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Where an AI job runs. */
enum class AiSource(
    val label: String,
    val detail: String,
) {
    AUTO("Automatic", "Pro if you have it, then your own key, then the on-device model"),
    PRO("Pro", "TwoBits runs it for you, within your plan's monthly allowance"),
    OWN_KEY("Your key", "Sent straight to your AI provider with your own key"),
    ON_DEVICE("On this phone", "Runs on the downloaded model; nothing leaves the phone"),
    ;

    companion object {
        fun fromName(name: String?): AiSource = entries.firstOrNull { it.name == name } ?: AUTO
    }
}

/** The source picked for each AI job, kept in the app's settings. */
class AiJobSettings(
    private val dataStore: DataStore<Preferences>,
) {
    fun source(op: String): Flow<AiSource> = dataStore.data.map { AiSource.fromName(it[key(op)]) }

    fun sources(ops: List<String>): Flow<Map<String, AiSource>> = dataStore.data.map { prefs -> ops.associateWith { AiSource.fromName(prefs[key(it)]) } }

    suspend fun current(op: String): AiSource = source(op).first()

    suspend fun set(
        op: String,
        source: AiSource,
    ) {
        dataStore.edit { if (source == AiSource.AUTO) it.remove(key(op)) else it[key(op)] = source.name }
    }

    private fun key(op: String) = stringPreferencesKey("ai_source_$op")
}
