package com.twobits.ruled.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.twobits.core.localmodels.LocalModelState
import com.twobits.core.localmodels.SpeechModel
import com.twobits.design.TwoBitsSpacing
import com.twobits.ruled.data.RuledSpeech
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SpeechModelsViewModel
    @Inject
    constructor(
        private val speech: RuledSpeech,
    ) : ViewModel() {
        val states = speech.phone.modelStates
        val preferred = speech.preferred.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), RuledSpeech.DEFAULT)

        fun download(model: SpeechModel) {
            viewModelScope.launch {
                speech.choose(model)
                speech.phone.download(model)
            }
        }

        fun choose(model: SpeechModel) = viewModelScope.launch { speech.choose(model) }

        fun delete(model: SpeechModel) = speech.phone.delete(model)

        private companion object {
            const val STOP_MS = 5_000L
        }
    }

/** The speech models Scrybe uses, to transcribe classes on this phone with no key and nothing uploaded. */
@Composable
fun SpeechModelsSection(viewModel: SpeechModelsViewModel = hiltViewModel()) {
    val states by viewModel.states.collectAsStateWithLifecycle()
    val preferred by viewModel.preferred.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(TwoBitsSpacing.half)) {
        Text("Transcribe on this phone", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(
            "Download a speech model to transcribe classes with no key, and without the audio leaving the phone. " +
                "It's slower than the cloud: an hour of class can take a while on older phones.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SpeechModel.entries.forEach { model ->
            val state = states[model] ?: LocalModelState.Absent
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = preferred == model, onClick = { viewModel.choose(model) }, enabled = state is LocalModelState.Ready)
                Column(Modifier.weight(1f)) {
                    Text("${model.displayName} · ${model.sizeLabel}", style = MaterialTheme.typography.bodyMedium)
                    Text(model.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    when (state) {
                        is LocalModelState.Acquiring -> LinearProgressIndicator(progress = { state.progressPercent / PERCENT }, modifier = Modifier.fillMaxWidth())
                        is LocalModelState.Error -> Text(state.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        else -> Unit
                    }
                }
                when (state) {
                    is LocalModelState.Ready -> TextButton(onClick = { viewModel.delete(model) }) { Text("Delete") }
                    is LocalModelState.Acquiring -> Unit
                    else -> TextButton(onClick = { viewModel.download(model) }) { Text("Download") }
                }
            }
        }
    }
}

private const val PERCENT = 100f
