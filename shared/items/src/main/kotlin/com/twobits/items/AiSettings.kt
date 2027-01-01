package com.twobits.items

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.twobits.network.llm.CloudLlmVendor
import com.twobits.network.llm.CloudTextClient
import com.twobits.network.llm.CloudTextRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Encrypts keys at rest; the apps pass the shared AndroidKeyStore crypto, tests pass plain text. */
interface KeyCodec {
    fun encode(plain: String): String

    fun decode(stored: String): String
}

/** Reads a key another TwoBits app already saved, so the person needn't paste it again. */
fun interface SiblingKeys {
    suspend fun read(vendor: CloudLlmVendor): String?
}

/** Which vendor and model a new app uses, and whether a key is there. */
data class AiSetup(
    val vendor: CloudLlmVendor = CloudLlmVendor.default,
    val model: String = CloudLlmVendor.default.defaultModel.apiName,
    val hasKey: Boolean = false,
)

/**
 * The bring-your-own-key setup the new apps share: a vendor, its model, and a key per vendor,
 * kept in the app's DataStore. A missing key reads through from a sibling TwoBits app once, and
 * is then kept here.
 */
class AiSettingsStore(
    private val dataStore: DataStore<Preferences>,
    private val codec: KeyCodec,
    private val siblings: SiblingKeys = SiblingKeys { null },
) {
    val setup: Flow<AiSetup> =
        dataStore.data.map { prefs ->
            val vendor = CloudLlmVendor.fromWireId(prefs[VENDOR])
            AiSetup(
                vendor = vendor,
                model = vendor.modelOrDefault(prefs[MODEL]).apiName,
                hasKey = !prefs[keyOf(vendor)].isNullOrBlank(),
            )
        }

    suspend fun setVendor(vendor: CloudLlmVendor) {
        dataStore.edit {
            it[VENDOR] = vendor.wireId
            it[MODEL] = vendor.defaultModel.apiName
        }
    }

    suspend fun setModel(model: String) {
        dataStore.edit { it[MODEL] = model }
    }

    suspend fun saveKey(
        vendor: CloudLlmVendor,
        key: String,
    ) {
        dataStore.edit { it[keyOf(vendor)] = codec.encode(key.trim()) }
    }

    suspend fun clearKey(vendor: CloudLlmVendor) {
        dataStore.edit { it.remove(keyOf(vendor)) }
    }

    /** The key saved in this app for [vendor], without asking sibling apps; null when there's none. */
    suspend fun ownKey(vendor: CloudLlmVendor): String? =
        dataStore.data
            .first()[keyOf(vendor)]
            ?.takeIf { it.isNotBlank() }
            ?.let { codec.decode(it) }
            ?.takeIf { it.isNotBlank() }

    /** The key for [vendor], from this app or, once, from a sibling app; null when there's none. */
    suspend fun key(vendor: CloudLlmVendor): String? {
        ownKey(vendor)?.let { return it }
        val shared = runCatching { siblings.read(vendor) }.getOrNull()?.trim()?.takeIf { it.isNotBlank() } ?: return null
        saveKey(vendor, shared)
        return shared
    }

    private fun keyOf(vendor: CloudLlmVendor) = stringPreferencesKey("ai_key_${vendor.wireId}")

    private companion object {
        val VENDOR = stringPreferencesKey("ai_vendor")
        val MODEL = stringPreferencesKey("ai_model")
    }
}

/** Thrown when there's no key to use; the screens say where to add one. */
class NoAiKeyException : IllegalStateException("Add an AI key in Settings to read photos.")

/** [TextModel] on the person's own key, through the shared client for OpenAI, Anthropic and Gemini. */
class CloudTextModel(
    private val client: CloudTextClient,
    private val settings: AiSettingsStore,
) : TextModel {
    override suspend fun complete(
        instructions: String,
        text: String,
        jpegImages: List<ByteArray>,
        maxOutputTokens: Int,
    ): String {
        val setup = settings.setup.first()
        val key = settings.key(setup.vendor) ?: throw NoAiKeyException()
        return client
            .generate(
                setup.vendor,
                key,
                setup.model,
                CloudTextRequest(instructions = instructions, userText = text, jpegImages = jpegImages, maxOutputTokens = maxOutputTokens),
            ).text
    }
}
