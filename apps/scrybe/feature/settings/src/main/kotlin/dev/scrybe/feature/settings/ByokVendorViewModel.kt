package dev.scrybe.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.twobits.network.llm.CloudKeyFormat
import com.twobits.network.llm.CloudLlmVendor
import com.twobits.securestore.SharedCredentialId
import com.twobits.securestore.ipc.SharedCredentialClient
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.scrybe.core.datastore.AppPreferencesDataStore
import dev.scrybe.core.transcription.ApiKeyProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** What the "Text AI vendor" card shows. OpenAI's key lives in the credentials panel above it. */
data class ByokVendorUiState(
    val vendor: CloudLlmVendor = CloudLlmVendor.default,
    val modelApiName: String = CloudLlmVendor.default.defaultModel.apiName,
    /** Saved keys for Anthropic and Gemini, by vendor. Never holds OpenAI's. */
    val savedKeys: Map<CloudLlmVendor, String> = emptyMap(),
    val draftKey: String = "",
    val message: String? = null,
) {
    val savedKey: String get() = savedKeys[vendor].orEmpty()
    val hasSavedKey: Boolean get() = savedKey.isNotBlank()
}

/**
 * Picks which hosted vendor runs Scrybe's text jobs on the user's own key, holds the Anthropic and
 * Gemini keys, and remembers a model per vendor. Audio jobs stay on OpenAI or on-device.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ByokVendorViewModel
    @Inject
    constructor(
        private val preferences: AppPreferencesDataStore,
        private val apiKeyProvider: ApiKeyProvider,
        private val credentialClient: SharedCredentialClient,
    ) : ViewModel() {
        private val savedKeys = MutableStateFlow<Map<CloudLlmVendor, String>>(emptyMap())
        private val draftKey = MutableStateFlow("")
        private val message = MutableStateFlow<String?>(null)

        private val vendor =
            preferences.byokVendor.map { CloudLlmVendor.fromWireId(it) }

        private val model =
            vendor.flatMapLatest { v ->
                preferences.byokVendorModel(v.wireId).map { v.modelOrDefault(it).apiName }
            }

        val uiState: StateFlow<ByokVendorUiState> =
            combine(vendor, model, savedKeys, draftKey, message) { v, m, keys, draft, msg ->
                ByokVendorUiState(vendor = v, modelApiName = m, savedKeys = keys, draftKey = draft, message = msg)
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ByokVendorUiState())

        init {
            viewModelScope.launch {
                savedKeys.value =
                    HOSTED_VENDORS
                        .associateWith { v ->
                            apiKeyProvider.getVendorKey(v)?.takeIf { it.isNotBlank() }
                                ?: credentialClient
                                    .readThrough(v.credentialId())
                                    ?.also { apiKeyProvider.setVendorKey(v, it) }
                                    .orEmpty()
                        }.filterValues { it.isNotBlank() }
            }
        }

        fun selectVendor(next: CloudLlmVendor) {
            draftKey.value = ""
            message.value = null
            viewModelScope.launch { preferences.setByokVendor(next.wireId) }
        }

        fun selectModel(apiName: String) {
            val current = uiState.value.vendor
            viewModelScope.launch { preferences.setByokVendorModel(current.wireId, apiName) }
        }

        fun updateDraftKey(value: String) {
            draftKey.value = value
            message.value = null
        }

        fun saveKey() {
            val current = uiState.value.vendor
            if (current == CloudLlmVendor.OPENAI) return
            val trimmed = draftKey.value.trim()
            if (!CloudKeyFormat.looksValid(current, trimmed)) {
                val guessed = CloudKeyFormat.guessVendor(trimmed)
                message.value =
                    if (guessed != null && guessed != current) {
                        "That looks like a ${guessed.displayName} key, not a ${current.displayName} key."
                    } else {
                        "That doesn't look like a ${current.displayName} key."
                    }
                return
            }
            viewModelScope.launch {
                apiKeyProvider.setVendorKey(current, trimmed)
                runCatching { credentialClient.mirror(current.credentialId(), trimmed) }
                savedKeys.value = savedKeys.value + (current to trimmed)
                draftKey.value = ""
                message.value = "${current.displayName} key saved"
            }
        }

        fun clearKey() {
            val current = uiState.value.vendor
            if (current == CloudLlmVendor.OPENAI) return
            viewModelScope.launch {
                // Siblings first, so nothing reads it back in between; not cancellable.
                withContext(NonCancellable) {
                    credentialClient.clear(current.credentialId())
                    apiKeyProvider.clearVendorKey(current)
                }
                savedKeys.value = savedKeys.value - current
                draftKey.value = ""
                message.value = "${current.displayName} key removed"
            }
        }

        private companion object {
            val HOSTED_VENDORS = listOf(CloudLlmVendor.ANTHROPIC, CloudLlmVendor.GEMINI)

            fun CloudLlmVendor.credentialId(): SharedCredentialId =
                when (this) {
                    CloudLlmVendor.ANTHROPIC -> SharedCredentialId.ANTHROPIC
                    CloudLlmVendor.GEMINI -> SharedCredentialId.GEMINI
                    CloudLlmVendor.OPENAI -> SharedCredentialId.OPENAI
                }
        }
    }
