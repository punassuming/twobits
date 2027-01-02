package com.twobits.ruled.ui.review

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Style
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.twobits.design.TwoBitsSpacing
import com.twobits.design.components.AppEmptyState
import com.twobits.design.components.TwoBitsTopAppBar
import com.twobits.ruled.data.RuledRepository
import com.twobits.ruled.domain.Grade
import com.twobits.ruled.domain.Scheduler
import com.twobits.ruled.ui.common.dayLabel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import com.twobits.ruled.data.Card as StudyCard

data class ReviewState(
    val loaded: Boolean = false,
    val queue: List<StudyCard> = emptyList(),
    val done: Int = 0,
    val total: Int = 0,
    val showingAnswer: Boolean = false,
    val preview: Map<Grade, String> = emptyMap(),
    /** "Your exam is Jan 14, so reviews finish by Jan 12." when the card's course has one. */
    val examNote: String? = null,
) {
    val current: StudyCard? get() = queue.firstOrNull()
}

@HiltViewModel
class ReviewViewModel
    @Inject
    constructor(
        handle: SavedStateHandle,
        private val repository: RuledRepository,
    ) : ViewModel() {
        private val courseId: Long? = (handle.get<Long>("courseId") ?: 0L).takeIf { it != 0L }
        val state = MutableStateFlow(ReviewState())

        init {
            viewModelScope.launch { load() }
        }

        /**
         * Picks up cards that came due since the queue was read, when the screen comes back (the
         * Review tab keeps this view model across tab switches). A session under way is left as it is.
         */
        fun reloadIfIdle() {
            if (state.value.loaded && state.value.current == null) viewModelScope.launch { load() }
        }

        private suspend fun load() {
            val due = repository.dueCards(courseId)
            state.value = ReviewState(loaded = true, queue = due, total = due.size)
            refresh()
        }

        fun show() {
            state.value = state.value.copy(showingAnswer = true)
        }

        fun grade(grade: Grade) =
            viewModelScope.launch {
                val card = state.value.current ?: return@launch
                repository.grade(card, grade)
                val rest = state.value.queue.drop(1)
                // A missed card comes back at the end of this session.
                val queue = if (grade == Grade.AGAIN) rest + card.copy(reps = 0, intervalDays = 0.0) else rest
                state.value = state.value.copy(queue = queue, done = state.value.done + if (grade == Grade.AGAIN) 0 else 1, showingAnswer = false)
                refresh()
            }

        private suspend fun refresh() {
            val card = state.value.current ?: return
            val exam = repository.course(card.courseId)?.examEpochDay
            val note =
                exam?.let {
                    val reviewBy = Scheduler.reviewBy(RuledRepository.examStart(it))
                    val byDay =
                        Instant
                            .ofEpochMilli(reviewBy)
                            .atZone(ZoneId.systemDefault())
                            .toLocalDate()
                            .toEpochDay()
                    "Your exam is ${dayLabel(it)}, so reviews are spaced to finish by ${dayLabel(byDay)}."
                }
            state.value = state.value.copy(preview = repository.preview(card), examNote = note)
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(
    onBack: (() -> Unit)?,
    viewModel: ReviewViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.reloadIfIdle() }
    Scaffold(
        topBar = {
            TwoBitsTopAppBar(
                title = if (state.total > 0) "Review · ${minOf(state.done + 1, state.total)} of ${state.total}" else "Review",
                onNavigateBack = onBack,
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = TwoBitsSpacing.screenH, vertical = TwoBitsSpacing.screenV), verticalArrangement = Arrangement.spacedBy(TwoBitsSpacing.section)) {
            if (state.total > 0) LinearProgressIndicator(progress = { state.done.toFloat() / state.total }, modifier = Modifier.fillMaxWidth())
            val card = state.current
            if (state.loaded && card == null) {
                AppEmptyState(
                    icon = Icons.Default.Style,
                    title = if (state.total == 0) "Nothing is due right now" else "All done for now",
                    subtitle = "Flashcards come from your lectures' notes and from Ask, and come back when they're due.",
                    modifier = Modifier.fillMaxWidth().padding(vertical = TwoBitsSpacing.section),
                    primaryActionLabel = onBack?.let { "Back" },
                    onPrimaryAction = { onBack?.invoke() },
                )
                return@Column
            }
            if (card == null) return@Column
            Card(Modifier.fillMaxWidth().weight(1f).clickable(enabled = !state.showingAnswer) { viewModel.show() }) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(TwoBitsSpacing.screenV)) {
                    Text("Question", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Text(card.question, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    if (state.showingAnswer) {
                        Text("Answer", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        Text(card.answer, style = MaterialTheme.typography.bodyLarge)
                        if (card.source.isNotBlank()) Text(card.source, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Text("Tap to show the answer", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            state.examNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (state.showingAnswer) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TwoBitsSpacing.item)) {
                    Grade.entries.forEach { grade ->
                        val label: @Composable () -> Unit = {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(grade.label)
                                state.preview[grade]?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
                            }
                        }
                        when (grade) {
                            Grade.GOOD -> Button(onClick = { viewModel.grade(grade) }, modifier = Modifier.weight(1f)) { label() }
                            Grade.AGAIN -> OutlinedButton(onClick = { viewModel.grade(grade) }, modifier = Modifier.weight(1f)) { label() }
                            else -> FilledTonalButton(onClick = { viewModel.grade(grade) }, modifier = Modifier.weight(1f)) { label() }
                        }
                    }
                }
            } else {
                Button(onClick = viewModel::show, modifier = Modifier.fillMaxWidth()) { Text("Show answer") }
            }
        }
    }
}
