package com.twobits.ruled.ui.ask

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.twobits.appkit.ai.NoAiSourceException
import com.twobits.design.TwoBitsSpacing
import com.twobits.design.components.TwoBitsTopAppBar
import com.twobits.ruled.data.Course
import com.twobits.ruled.data.RuledRepository
import com.twobits.ruled.ui.common.Notice
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** One question and its answer, with where the answer came from. */
data class Exchange(
    val question: String,
    val answer: String? = null,
    val sources: List<String> = emptyList(),
    val note: String? = null,
)

@HiltViewModel
class AskViewModel
    @Inject
    constructor(
        handle: SavedStateHandle,
        private val repository: RuledRepository,
    ) : ViewModel() {
        private val courseId: Long = handle["courseId"] ?: 0L
        val course: StateFlow<Course?> = repository.observeCourse(courseId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
        val exchanges = MutableStateFlow<List<Exchange>>(emptyList())
        val busy = MutableStateFlow(false)
        val error = MutableStateFlow<String?>(null)

        fun ask(question: String) =
            viewModelScope.launch {
                val q = question.trim().takeIf { it.isNotEmpty() } ?: return@launch
                busy.value = true
                error.value = null
                exchanges.value = exchanges.value + Exchange(q)
                runCatching { repository.ask(courseId, q) }
                    .onSuccess { answer -> replaceLast { it.copy(answer = answer.answer, sources = answer.sources) } }
                    .onFailure {
                        exchanges.value = exchanges.value.dropLast(1)
                        error.value = if (it is NoAiSourceException) "Set up AI in Settings to ask about your course." else it.message
                    }
                busy.value = false
            }

        /** Follow-ups that reuse the last answer. */
        fun simpler() =
            exchanges.value
                .lastOrNull()
                ?.answer
                ?.let { ask("Explain that more simply: $it") }

        fun makeCards() =
            viewModelScope.launch {
                val last = exchanges.value.lastOrNull()?.takeIf { it.answer != null } ?: return@launch
                busy.value = true
                runCatching { repository.cardsFrom(courseId, "Q: ${last.question}\nA: ${last.answer}", "Ask") }
                    .onSuccess { made -> replaceLast { it.copy(note = "Made $made flashcards. They're due now in Review.") } }
                    .onFailure { error.value = it.message }
                busy.value = false
            }

        private fun replaceLast(change: (Exchange) -> Exchange) {
            val list = exchanges.value
            if (list.isNotEmpty()) exchanges.value = list.dropLast(1) + change(list.last())
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AskScreen(
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: AskViewModel = hiltViewModel(),
) {
    val course by viewModel.course.collectAsStateWithLifecycle()
    val exchanges by viewModel.exchanges.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    var text by remember { mutableStateOf("") }
    val list = rememberLazyListState()
    LaunchedEffect(exchanges.size, busy) { if (exchanges.isNotEmpty()) list.animateScrollToItem(exchanges.size) }
    Scaffold(topBar = { TwoBitsTopAppBar(title = "Ask ${course?.name.orEmpty()}", onNavigateBack = onBack) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(horizontal = TwoBitsSpacing.screenH, vertical = TwoBitsSpacing.screenV), verticalArrangement = Arrangement.spacedBy(TwoBitsSpacing.screenV)) {
                item {
                    Text(
                        "Answers come only from this course's notes, transcripts and page photos, with where each came from.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(exchanges) { exchange ->
                    Column(verticalArrangement = Arrangement.spacedBy(TwoBitsSpacing.item)) {
                        Card(
                            Modifier.fillMaxWidth(0.85f).align(Alignment.End),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                        ) { Text(exchange.question, Modifier.padding(12.dp)) }
                        exchange.answer?.let { answer ->
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(TwoBitsSpacing.item)) {
                                    Text(answer)
                                    exchange.sources.forEach { source ->
                                        Text(source, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
                                    }
                                    exchange.note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                                }
                            }
                        }
                    }
                }
                if (busy) item { CircularProgressIndicator() }
                error?.let { message ->
                    item { Notice(message, action = { if (message.contains("Settings")) TextButton(onClick = onOpenSettings) { Text("Settings") } }) }
                }
            }
            if (exchanges.lastOrNull()?.answer != null && !busy) {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(TwoBitsSpacing.item)) {
                    AssistChip(onClick = viewModel::makeCards, label = { Text("Make 5 flashcards") })
                    AssistChip(onClick = { viewModel.simpler() }, label = { Text("Simpler, please") })
                }
            }
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(text, { text = it }, Modifier.weight(1f), placeholder = { Text("Ask about this course…") })
                IconButton(onClick = {
                    viewModel.ask(text)
                    text = ""
                }, enabled = text.isNotBlank() && !busy) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Ask") }
            }
        }
    }
}
