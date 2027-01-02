package com.twobits.ruled.ui.lecture

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.twobits.design.components.ConfirmDialog
import com.twobits.design.components.TwoBitsTopAppBar
import com.twobits.ruled.data.Course
import com.twobits.ruled.data.Lecture
import com.twobits.ruled.data.LectureStatus
import com.twobits.ruled.data.RuledRepository
import com.twobits.ruled.domain.QuizQuestion
import com.twobits.ruled.domain.passages
import com.twobits.ruled.domain.stamp
import com.twobits.ruled.ui.common.Notice
import com.twobits.ruled.ui.common.lengthLabel
import com.twobits.ruled.ui.course.CardEditor
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.twobits.ruled.data.Card as StudyCard

data class LectureState(
    val lecture: Lecture? = null,
    val course: Course? = null,
    val cards: List<StudyCard> = emptyList(),
)

data class QuizState(
    val loading: Boolean = false,
    val questions: List<QuizQuestion> = emptyList(),
    val error: String? = null,
)

@HiltViewModel
class LectureViewModel
    @Inject
    constructor(
        handle: SavedStateHandle,
        private val repository: RuledRepository,
    ) : ViewModel() {
        private val lectureId: Long = handle["lectureId"] ?: 0L
        private val lecture = repository.observeLecture(lectureId)

        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        val state: StateFlow<LectureState> =
            combine(
                lecture,
                lecture.flatMapLatest { it?.let { l -> repository.observeCourse(l.courseId) } ?: flowOf(null) },
                repository.observeLectureCards(lectureId),
            ) { l, c, cards -> LectureState(l, c, cards) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LectureState())

        val quiz = MutableStateFlow(QuizState())

        fun retry() = repository.processInBackground(lectureId)

        fun makeQuiz() =
            viewModelScope.launch {
                val current = state.value.lecture ?: return@launch
                quiz.value = QuizState(loading = true)
                quiz.value =
                    runCatching { QuizState(questions = repository.quiz(current)) }
                        .getOrElse { QuizState(error = if (it is NoAiSourceException) "Set up AI in Settings to make a quiz." else it.message) }
            }

        fun saveCard(card: StudyCard) = viewModelScope.launch { repository.saveCard(card) }

        fun deleteCard(card: StudyCard) = viewModelScope.launch { repository.deleteCard(card) }

        fun delete(onDone: () -> Unit) =
            viewModelScope.launch {
                state.value.lecture?.let { repository.deleteLecture(it) }
                onDone()
            }
    }

private val TABS = listOf("Notes", "Cards", "Quiz", "Transcript")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LectureScreen(
    onBack: () -> Unit,
    onReview: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: LectureViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val quiz by viewModel.quiz.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var deleting by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<StudyCard?>(null) }
    val lecture = state.lecture
    Scaffold(
        topBar = {
            TwoBitsTopAppBar(
                title = lecture?.let { it.title.ifBlank { "Lecture ${it.number}" } }.orEmpty(),
                onNavigateBack = onBack,
                actions = { IconButton(onClick = { deleting = true }) { Icon(Icons.Default.Delete, contentDescription = "Delete lecture") } },
            )
        },
    ) { padding ->
        if (lecture == null) return@Scaffold
        Column(Modifier.fillMaxSize().padding(padding)) {
            Text(
                "${state.course?.name.orEmpty()} · lecture ${lecture.number} · ${lengthLabel(lecture.durationMs)}",
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when (lecture.status) {
                LectureStatus.TRANSCRIBING, LectureStatus.WRITING, LectureStatus.RECORDED ->
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TwoBitsSpacing.screenV)) {
                        CircularProgressIndicator(Modifier.size(24.dp))
                        Text(if (lecture.status == LectureStatus.WRITING) "Writing notes and flashcards…" else "Transcribing the recording…")
                    }
                LectureStatus.FAILED ->
                    Notice(
                        lecture.error.ifBlank { "Something went wrong." },
                        Modifier.padding(16.dp),
                        title = "The notes aren't done",
                        action = {
                            if (lecture.error.contains("Settings")) TextButton(onClick = onOpenSettings) { Text("Settings") }
                            TextButton(onClick = viewModel::retry) { Text("Try again") }
                        },
                    )
            }
            PrimaryTabRow(selectedTabIndex = tab) {
                TABS.forEachIndexed { index, label -> Tab(selected = tab == index, onClick = { tab = index }, text = { Text(label) }) }
            }
            when (tab) {
                0 -> NotesView(lecture.notes)
                1 -> LectureCards(state.cards, onReview = { onReview(lecture.courseId) }, onEdit = { editing = it })
                2 -> QuizView(quiz, enabled = lecture.notes.isNotBlank(), onMake = viewModel::makeQuiz, onOpenSettings = onOpenSettings)
                else -> TranscriptView(lecture.transcript)
            }
        }
    }
    if (deleting) {
        ConfirmDialog(
            title = "Delete this lecture?",
            text = "The recording, transcript, notes and its flashcards are deleted from this phone.",
            onConfirm = { viewModel.delete(onBack) },
            onDismiss = { deleting = false },
            dismissLabel = "Cancel",
        )
    }
    editing?.let { card ->
        CardEditor(card, onSave = {
            viewModel.saveCard(it)
            editing = null
        }, onDelete = {
            viewModel.deleteCard(card)
            editing = null
        }, onDismiss = { editing = null })
    }
}

/** One line of the notes, as shown. */
sealed interface NoteLine {
    data class Heading(
        val time: String?,
        val text: String,
    ) : NoteLine

    data class Point(
        val text: String,
    ) : NoteLine

    data class Plain(
        val text: String,
    ) : NoteLine
}

private val HEADING_TIME = Regex("""^\[((\d{1,2}:)?\d{2}:\d{2})]\s*""")

/** The Markdown the notes step writes, as headings with their time marks and points. */
fun noteLines(notes: String): List<NoteLine> =
    notes.lines().mapNotNull { raw ->
        val line = raw.trim()
        when {
            line.isEmpty() -> null
            line.startsWith("#") -> {
                val text = line.trimStart('#').trim()
                val time = HEADING_TIME.find(text)
                NoteLine.Heading(time?.groupValues?.get(1), if (time != null) text.substring(time.range.last + 1) else text)
            }
            line.startsWith("- ") || line.startsWith("* ") -> NoteLine.Point(line.substring(2).replace("**", ""))
            else -> NoteLine.Plain(line.replace("**", ""))
        }
    }

@Composable
private fun NotesView(notes: String) {
    val lines = remember(notes) { noteLines(notes) }
    LazyColumn(contentPadding = PaddingValues(horizontal = TwoBitsSpacing.screenH, vertical = TwoBitsSpacing.screenV), verticalArrangement = Arrangement.spacedBy(TwoBitsSpacing.half)) {
        if (lines.isEmpty()) item { Text("Notes show here when they're written.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(lines) { line ->
            when (line) {
                is NoteLine.Heading ->
                    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(TwoBitsSpacing.row), verticalAlignment = Alignment.CenterVertically) {
                        line.time?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary) }
                        Text(line.text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                is NoteLine.Point -> Text("•  ${line.text}", style = MaterialTheme.typography.bodyMedium)
                is NoteLine.Plain -> Text(line.text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun LectureCards(
    cards: List<StudyCard>,
    onReview: () -> Unit,
    onEdit: (StudyCard) -> Unit,
) {
    val now = remember { System.currentTimeMillis() }
    LazyColumn(contentPadding = PaddingValues(horizontal = TwoBitsSpacing.screenH, vertical = TwoBitsSpacing.screenV), verticalArrangement = Arrangement.spacedBy(TwoBitsSpacing.row)) {
        val due = cards.count { it.dueAt <= now }
        if (due > 0) item { Button(onClick = onReview, modifier = Modifier.fillMaxWidth()) { Text("Review $due due") } }
        if (cards.isEmpty()) item { Text("Flashcards are made with the notes.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(cards, key = { it.id }) { card ->
            Card(Modifier.fillMaxWidth().clickable { onEdit(card) }) {
                Column(Modifier.padding(14.dp)) {
                    Text(card.question, fontWeight = FontWeight.SemiBold)
                    Text(card.answer, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun QuizView(
    quiz: QuizState,
    enabled: Boolean,
    onMake: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val picked = remember(quiz.questions) { mutableStateMapOf<Int, Int>() }
    LazyColumn(contentPadding = PaddingValues(horizontal = TwoBitsSpacing.screenH, vertical = TwoBitsSpacing.screenV), verticalArrangement = Arrangement.spacedBy(TwoBitsSpacing.screenV)) {
        item {
            OutlinedButton(onClick = onMake, enabled = enabled && !quiz.loading, modifier = Modifier.fillMaxWidth()) {
                Text(if (quiz.questions.isEmpty()) "Make a quiz from the notes" else "New quiz")
            }
        }
        if (quiz.loading) item { CircularProgressIndicator() }
        quiz.error?.let { message ->
            item { Notice(message, action = { if (message.contains("Settings")) TextButton(onClick = onOpenSettings) { Text("Settings") } }) }
        }
        if (quiz.questions.isNotEmpty() && picked.size == quiz.questions.size) {
            item {
                val right = quiz.questions.indices.count { picked[it] == quiz.questions[it].answer }
                Text("$right of ${quiz.questions.size} right", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
        }
        itemsIndexed(quiz.questions) { index, question ->
            Card {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(TwoBitsSpacing.half)) {
                    Text("${index + 1}. ${question.question}", fontWeight = FontWeight.SemiBold)
                    val choice = picked[index]
                    question.choices.forEachIndexed { c, text ->
                        val right = c == question.answer
                        val colors =
                            when {
                                choice == null -> CardDefaults.cardColors()
                                right -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                                c == choice -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                                else -> CardDefaults.cardColors()
                            }
                        Card(Modifier.fillMaxWidth().clickable(enabled = choice == null) { picked[index] = c }, colors = colors) {
                            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TwoBitsSpacing.item)) {
                                if (choice != null && (right || c == choice)) {
                                    Icon(if (right) Icons.Default.CheckCircle else Icons.Default.Close, contentDescription = if (right) "Right" else "Wrong", Modifier.size(18.dp))
                                }
                                Text(text)
                            }
                        }
                    }
                    if (choice != null && question.why.isNotBlank()) {
                        Text(question.why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun TranscriptView(transcript: String) {
    val parts = remember(transcript) { passages(transcript) }
    LazyColumn(contentPadding = PaddingValues(horizontal = TwoBitsSpacing.screenH, vertical = TwoBitsSpacing.screenV), verticalArrangement = Arrangement.spacedBy(TwoBitsSpacing.screenV)) {
        if (parts.isEmpty()) item { Text("The transcript shows here when it's made.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(parts) { part ->
            Column {
                Text(stamp(part.atMs), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text(part.text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
