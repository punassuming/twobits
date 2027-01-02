package com.twobits.ruled.ui.record

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.twobits.design.TwoBitsSpacing
import com.twobits.design.components.TwoBitsTopAppBar
import com.twobits.ruled.data.RuledRepository
import com.twobits.ruled.domain.stamp
import com.twobits.ruled.recording.LectureRecorder
import com.twobits.ruled.recording.RecorderState
import com.twobits.ruled.recording.RecordingService
import com.twobits.ruled.ui.common.Notice
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class RecordViewModel
    @Inject
    constructor(
        handle: SavedStateHandle,
        private val repository: RuledRepository,
        private val recorder: LectureRecorder,
    ) : ViewModel() {
        private val courseId: Long = handle["courseId"] ?: 0L
        val state: StateFlow<RecorderState> = recorder.state
        val error = MutableStateFlow<String?>(null)

        fun start(context: Context) =
            viewModelScope.launch {
                if (recorder.state.value.recording) return@launch
                val (lectureId, folder) = repository.newLecture(courseId)
                runCatching {
                    RecordingService.start(context)
                    recorder.start(lectureId, folder)
                }.onFailure {
                    RecordingService.stop(context)
                    error.value = "The microphone couldn't start: ${it.message}"
                    repository.finishRecording(lectureId, 0)
                }
            }

        fun pause() = recorder.pause()

        fun resume() = recorder.resume()

        /** Stops, files the recording and starts the notes; calls back with the lecture to open. */
        fun stop(
            context: Context,
            onDone: (Long) -> Unit,
        ) = viewModelScope.launch {
            val lectureId = recorder.state.value.lectureId ?: return@launch
            val length = recorder.stop()
            RecordingService.stop(context)
            repository.finishRecording(lectureId, length)
            onDone(lectureId)
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordScreen(
    onBack: () -> Unit,
    onFinished: (Long) -> Unit,
    viewModel: RecordViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var leaving by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { viewModel.start(context) }
    BackHandler(enabled = state.recording) { leaving = true }
    Scaffold(
        topBar = {
            TwoBitsTopAppBar(title = "Recording", onNavigateBack = { if (state.recording) leaving = true else onBack() })
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
        ) {
            error?.let { Notice(it) }
            Text(stamp(state.elapsedMs), style = MaterialTheme.typography.displayLarge, fontWeight = FontWeight.SemiBold)
            Text(
                if (state.paused) "Paused" else "Recording. You can turn the screen off.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TwoBitsSpacing.screenV)) {
                FilledTonalButton(onClick = { if (state.paused) viewModel.resume() else viewModel.pause() }, enabled = state.recording, modifier = Modifier.weight(1f)) {
                    Icon(if (state.paused) Icons.Default.PlayArrow else Icons.Default.Pause, contentDescription = null)
                    Text(if (state.paused) " Resume" else " Pause")
                }
                Button(onClick = { viewModel.stop(context, onFinished) }, enabled = state.recording, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Stop, contentDescription = null)
                    Text(" Stop")
                }
            }
            Text(
                "When you stop, the recording is transcribed and notes are written with the AI you picked in Settings: Pro, your OpenAI key, or this phone.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (leaving) {
        AlertDialog(
            onDismissRequest = { leaving = false },
            title = { Text("Stop recording?") },
            text = { Text("Stopping files this recording and starts its notes.") },
            confirmButton = {
                TextButton(onClick = {
                    leaving = false
                    viewModel.stop(context, onFinished)
                }) { Text("Stop and write notes") }
            },
            dismissButton = { TextButton(onClick = { leaving = false }) { Text("Keep recording") } },
        )
    }
}
