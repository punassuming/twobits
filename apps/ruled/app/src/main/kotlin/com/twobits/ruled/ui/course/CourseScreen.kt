package com.twobits.ruled.ui.course

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QuestionAnswer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.twobits.appkit.ai.NoAiSourceException
import com.twobits.appkit.ui.FileStateSaver
import com.twobits.appkit.ui.rememberTakePicture
import com.twobits.design.TwoBitsSpacing
import com.twobits.design.components.ConfirmDialog
import com.twobits.design.components.TwoBitsTopAppBar
import com.twobits.items.PhotoFiles
import com.twobits.ruled.data.Course
import com.twobits.ruled.data.Lecture
import com.twobits.ruled.data.LectureStatus
import com.twobits.ruled.data.PagePhoto
import com.twobits.ruled.data.PlanEntry
import com.twobits.ruled.data.RuledRepository
import com.twobits.ruled.domain.CoursePlan
import com.twobits.ruled.domain.PlanKind
import com.twobits.ruled.domain.PlanLine
import com.twobits.ruled.domain.SyllabusPlan
import com.twobits.ruled.ui.common.ExamDateDialog
import com.twobits.ruled.ui.common.Notice
import com.twobits.ruled.ui.common.dayLabel
import com.twobits.ruled.ui.common.lengthLabel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import javax.inject.Inject
import com.twobits.ruled.data.Card as StudyCard

data class CourseState(
    val course: Course? = null,
    val lectures: List<Lecture> = emptyList(),
    val cards: List<StudyCard> = emptyList(),
    val pages: List<PagePhoto> = emptyList(),
    val dueCount: Int = 0,
)

@HiltViewModel
class CourseViewModel
    @Inject
    constructor(
        handle: SavedStateHandle,
        private val repository: RuledRepository,
        private val photos: PhotoFiles,
    ) : ViewModel() {
        val courseId: Long = handle["courseId"] ?: 0L

        val state: StateFlow<CourseState> =
            combine(
                repository.observeCourse(courseId),
                repository.observeLectures(courseId),
                repository.observeCards(courseId),
                repository.observePages(courseId),
            ) { course, lectures, cards, pages ->
                val now = System.currentTimeMillis()
                CourseState(course, lectures, cards, pages, cards.count { it.dueAt <= now })
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CourseState())

        /** A page being read, and any problem reading it. */
        val readingPage = MutableStateFlow(false)
        val error = MutableStateFlow<String?>(null)

        val fileAuthority: String get() = photos.authority

        fun newCameraFile(): File = photos.newCameraFile()

        fun pagePicked(
            uri: android.net.Uri,
            onDone: (Long) -> Unit,
        ) = viewModelScope.launch {
            val file = photos.import(uri)
            if (file == null) error.value = "That photo couldn't be read." else readPage(file, onDone)
        }

        fun pageTaken(
            file: File,
            onDone: (Long) -> Unit,
        ) = viewModelScope.launch { readPage(file, onDone) }

        private suspend fun readPage(
            file: File,
            onDone: (Long) -> Unit,
        ) {
            readingPage.value = true
            error.value = null
            runCatching { repository.addPage(courseId, file) }
                .onSuccess(onDone)
                .onFailure { error.value = if (it is NoAiSourceException) "Set up AI in Settings to get help with a page." else it.message }
            readingPage.value = false
        }

        fun rename(name: String) = viewModelScope.launch { state.value.course?.let { repository.renameCourse(it, name) } }

        fun setExam(day: LocalDate?) = viewModelScope.launch { state.value.course?.let { repository.setExam(it, day) } }

        fun delete(onDone: () -> Unit) =
            viewModelScope.launch {
                state.value.course?.let { repository.deleteCourse(it) }
                onDone()
            }

        val plan: StateFlow<List<PlanEntry>> = repository.observePlan(courseId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

        /** A syllabus read and waiting for the student to check it. */
        val pendingPlan = MutableStateFlow<SyllabusPlan?>(null)
        val readingSyllabus = MutableStateFlow(false)

        fun syllabusPicked(uri: android.net.Uri) =
            viewModelScope.launch {
                val file = photos.import(uri)
                if (file == null) error.value = "That photo couldn't be read." else readSyllabus(file)
            }

        fun syllabusTaken(file: File) = viewModelScope.launch { readSyllabus(file) }

        private suspend fun readSyllabus(file: File) {
            readingSyllabus.value = true
            error.value = null
            runCatching { repository.readSyllabus(file) }
                .onSuccess { pendingPlan.value = it }
                .onFailure { error.value = if (it is NoAiSourceException) "Set up AI in Settings to read a syllabus." else it.message }
            photos.delete(file.path)
            readingSyllabus.value = false
        }

        fun savePlan() =
            viewModelScope.launch {
                pendingPlan.value?.let { repository.savePlan(courseId, it) }
                pendingPlan.value = null
            }

        fun discardPlan() {
            pendingPlan.value = null
        }

        fun moveEntry(
            entry: PlanEntry,
            day: LocalDate,
        ) = viewModelScope.launch { repository.moveEntry(entry, day) }

        /** The plan as a calendar file in the cache, to share with a calendar app. */
        fun calendarFile(context: android.content.Context): File {
            val lines = plan.value.map { PlanLine(LocalDate.ofEpochDay(it.epochDay), it.kind, it.title, it.lecture) }
            val stamp =
                java.time.format.DateTimeFormatter
                    .ofPattern("yyyyMMdd'T'HHmmss'Z'")
                    .format(java.time.ZonedDateTime.now(java.time.ZoneOffset.UTC))
            return File(context.cacheDir, "ruled-course-plan.ics").apply {
                writeText(
                    CoursePlan.ics(
                        state.value.course
                            ?.name
                            .orEmpty(),
                        lines,
                        stamp,
                    ),
                )
            }
        }

        fun saveCard(card: StudyCard) = viewModelScope.launch { repository.saveCard(card) }

        fun deleteCard(card: StudyCard) = viewModelScope.launch { repository.deleteCard(card) }
    }

private val TABS = listOf("Lectures", "Cards", "Pages", "Plan")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseScreen(
    onBack: () -> Unit,
    onRecord: (Long) -> Unit,
    onOpenLecture: (Long) -> Unit,
    onOpenPage: (Long) -> Unit,
    onReview: (Long) -> Unit,
    onAsk: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: CourseViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val plan by viewModel.plan.collectAsStateWithLifecycle()
    val pendingPlan by viewModel.pendingPlan.collectAsStateWithLifecycle()
    val readingSyllabus by viewModel.readingSyllabus.collectAsStateWithLifecycle()
    var syllabusCamera by rememberSaveable { mutableStateOf(false) }
    var fixing by remember { mutableStateOf<PlanEntry?>(null) }
    val readingPage by viewModel.readingPage.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var pickingExam by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<StudyCard?>(null) }
    var cameraFile by rememberSaveable(stateSaver = FileStateSaver) { mutableStateOf<File?>(null) }
    val takePicture =
        rememberTakePicture { saved ->
            cameraFile?.takeIf { saved }?.let { if (syllabusCamera) viewModel.syllabusTaken(it) else viewModel.pageTaken(it, onOpenPage) }
            syllabusCamera = false
        }
    val pickSyllabus = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { viewModel.syllabusPicked(it) } }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { viewModel.pagePicked(it, onOpenPage) } }
    val askMic =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
            if (granted[Manifest.permission.RECORD_AUDIO] == true) onRecord(viewModel.courseId)
        }
    Scaffold(
        topBar = {
            TwoBitsTopAppBar(
                title = state.course?.name.orEmpty(),
                onNavigateBack = onBack,
                actions = {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = "More") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Rename") }, onClick = {
                            menu = false
                            renaming = true
                        })
                        DropdownMenuItem(text = { Text(if (state.course?.examEpochDay == null) "Set exam date" else "Change exam date") }, onClick = {
                            menu = false
                            pickingExam = true
                        })
                        DropdownMenuItem(text = { Text("Delete course") }, onClick = {
                            menu = false
                            deleting = true
                        })
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(TwoBitsSpacing.item)) {
                Button(onClick = {
                    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    // The notification lets the recording keep going with the screen off; the microphone is what's needed.
                    val wanted =
                        listOfNotNull(
                            Manifest.permission.RECORD_AUDIO,
                            Manifest.permission.POST_NOTIFICATIONS.takeIf { android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU },
                        )
                    if (granted) onRecord(viewModel.courseId) else askMic.launch(wanted.toTypedArray())
                }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Mic, contentDescription = null)
                    Text(" Record")
                }
                FilledTonalButton(onClick = {
                    val file = viewModel.newCameraFile()
                    cameraFile = file
                    takePicture.launch(FileProvider.getUriForFile(context, viewModel.fileAuthority, file))
                }, enabled = !readingPage, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null)
                    Text(" Page")
                }
                OutlinedButton(onClick = { onAsk(viewModel.courseId) }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.QuestionAnswer, contentDescription = null)
                    Text(" Ask")
                }
            }
            state.course?.examEpochDay?.let {
                Text(
                    "Exam ${dayLabel(it)} · reviews are spaced to finish two days before",
                    Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (readingPage) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TwoBitsSpacing.row)) {
                    CircularProgressIndicator(Modifier.padding(2.dp))
                    Text("Reading the page…")
                }
            }
            error?.let { message ->
                Notice(
                    message,
                    Modifier.padding(16.dp),
                    action = { if (message.contains("Settings")) TextButton(onClick = onOpenSettings) { Text("Settings") } },
                )
            }
            PrimaryTabRow(selectedTabIndex = tab) {
                TABS.forEachIndexed { index, label ->
                    val count =
                        when (index) {
                            0 -> state.lectures.size
                            1 -> state.cards.size
                            2 -> state.pages.size
                            else -> plan.count { it.kind == PlanKind.CLASS }
                        }
                    Tab(selected = tab == index, onClick = { tab = index }, text = { Text(if (count > 0) "$label · $count" else label) })
                }
            }
            when (tab) {
                0 -> LectureList(state.lectures, onOpenLecture)
                1 -> CardList(state.cards, state.dueCount, onReview = { onReview(viewModel.courseId) }, onEdit = { editing = it })
                2 ->
                    PageList(state.pages, onOpenPage) {
                        pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                else ->
                    PlanList(
                        plan = plan,
                        lectures = state.lectures,
                        reading = readingSyllabus,
                        onShoot = {
                            val file = viewModel.newCameraFile()
                            cameraFile = file
                            syllabusCamera = true
                            takePicture.launch(FileProvider.getUriForFile(context, viewModel.fileAuthority, file))
                        },
                        onPick = { pickSyllabus.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        onFix = { fixing = it },
                        onCalendar = {
                            val uri = FileProvider.getUriForFile(context, viewModel.fileAuthority, viewModel.calendarFile(context))
                            val send = Intent(Intent.ACTION_SEND).setType("text/calendar").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            context.startActivity(Intent.createChooser(send, "Add to calendar"))
                        },
                    )
            }
        }
    }
    pendingPlan?.let { checked ->
        PlanCheckDialog(checked, onSave = viewModel::savePlan, onDiscard = viewModel::discardPlan, replacing = plan.isNotEmpty())
    }
    fixing?.let { entry ->
        val pickerState =
            rememberDatePickerState(
                initialSelectedDateMillis =
                    LocalDate
                        .ofEpochDay(entry.epochDay)
                        .atStartOfDay(ZoneOffset.UTC)
                        .toInstant()
                        .toEpochMilli(),
            )
        DatePickerDialog(
            onDismissRequest = { fixing = null },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { millis -> viewModel.moveEntry(entry, Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()) }
                    fixing = null
                }) { Text("Move") }
            },
            dismissButton = { TextButton(onClick = { fixing = null }) { Text("Cancel") } },
        ) { DatePicker(state = pickerState, title = { Text("Fix the date of ${entry.title}", Modifier.padding(16.dp)) }) }
    }
    if (renaming) {
        var name by remember { mutableStateOf(state.course?.name.orEmpty()) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename course") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    viewModel.rename(name)
                    renaming = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
        )
    }
    if (pickingExam) {
        ExamDateDialog(state.course?.examEpochDay, onPick = {
            viewModel.setExam(it)
            pickingExam = false
        }, onDismiss = { pickingExam = false })
    }
    if (deleting) {
        ConfirmDialog(
            title = "Delete ${state.course?.name}?",
            text = "Its recordings, notes, flashcards and page photos are deleted from this phone. This can't be undone.",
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

@Composable
private fun LectureList(
    lectures: List<Lecture>,
    onOpen: (Long) -> Unit,
) {
    LazyColumn(contentPadding = PaddingValues(horizontal = TwoBitsSpacing.screenH, vertical = TwoBitsSpacing.screenV), verticalArrangement = Arrangement.spacedBy(TwoBitsSpacing.row)) {
        if (lectures.isEmpty()) item { EmptyText("Tap Record at the start of class. Ruled keeps recording with the screen off.") }
        items(lectures, key = { it.id }) { lecture ->
            Card(Modifier.fillMaxWidth().clickable { onOpen(lecture.id) }) {
                Column(Modifier.padding(14.dp)) {
                    Text(
                        "Lecture ${lecture.number}" +
                            lecture.title
                                .takeIf { it.isNotBlank() }
                                ?.let { ": $it" }
                                .orEmpty(),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "${dayLabel(
                            java.time.Instant
                                .ofEpochMilli(lecture.recordedAt)
                                .atZone(java.time.ZoneId.systemDefault())
                                .toLocalDate()
                                .toEpochDay(),
                        )} · ${lengthLabel(lecture.durationMs)} · ${statusLabel(lecture.status)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

fun statusLabel(status: String) =
    when (status) {
        LectureStatus.RECORDED -> "recorded"
        LectureStatus.TRANSCRIBING -> "transcribing…"
        LectureStatus.WRITING -> "writing notes…"
        LectureStatus.READY -> "notes ready"
        else -> "needs another try"
    }

@Composable
private fun CardList(
    cards: List<StudyCard>,
    due: Int,
    onReview: () -> Unit,
    onEdit: (StudyCard) -> Unit,
) {
    LazyColumn(contentPadding = PaddingValues(horizontal = TwoBitsSpacing.screenH, vertical = TwoBitsSpacing.screenV), verticalArrangement = Arrangement.spacedBy(TwoBitsSpacing.row)) {
        if (cards.isEmpty()) item { EmptyText("Flashcards come from your lectures' notes and from Ask.") }
        if (due > 0) item { Button(onClick = onReview, modifier = Modifier.fillMaxWidth()) { Text("Review $due due") } }
        items(cards, key = { it.id }) { card ->
            Card(Modifier.fillMaxWidth().clickable { onEdit(card) }) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(card.question, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Text(card.answer, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (card.source.isNotBlank()) Text(card.source, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Icon(Icons.Default.Edit, contentDescription = "Edit card", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun PageList(
    pages: List<PagePhoto>,
    onOpen: (Long) -> Unit,
    onPick: () -> Unit,
) {
    LazyColumn(contentPadding = PaddingValues(horizontal = TwoBitsSpacing.screenH, vertical = TwoBitsSpacing.screenV), verticalArrangement = Arrangement.spacedBy(TwoBitsSpacing.row)) {
        item {
            OutlinedButton(onClick = onPick, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                Text(" Choose a page photo")
            }
        }
        if (pages.isEmpty()) item { EmptyText("Photograph a worksheet or textbook page for hints that build, with the answer kept back.") }
        items(pages, key = { it.id }) { page ->
            Card(Modifier.fillMaxWidth().clickable { onOpen(page.id) }) {
                Column(Modifier.padding(14.dp)) {
                    Text(page.title.ifBlank { "Page" }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(page.problem.ifBlank { "Not read yet" }, style = MaterialTheme.typography.bodySmall, maxLines = 2, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun EmptyText(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun CardEditor(
    card: StudyCard,
    onSave: (StudyCard) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var question by remember { mutableStateOf(card.question) }
    var answer by remember { mutableStateOf(card.answer) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit card") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(TwoBitsSpacing.item)) {
                OutlinedTextField(question, { question = it }, label = { Text("Question") })
                OutlinedTextField(answer, { answer = it }, label = { Text("Answer") })
            }
        },
        confirmButton = {
            TextButton(enabled = question.isNotBlank() && answer.isNotBlank(), onClick = {
                onSave(card.copy(question = question.trim(), answer = answer.trim()))
            }) { Text("Save") }
        },
        dismissButton = {
            Row {
                onDelete?.let { IconButton(onClick = it) { Icon(Icons.Default.Delete, contentDescription = "Delete card") } }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

/** The course plan: every class slot, exam and due date, with what's this week marked (canvas "Course plan"). */
@Composable
private fun PlanList(
    plan: List<PlanEntry>,
    lectures: List<Lecture>,
    reading: Boolean,
    onShoot: () -> Unit,
    onPick: () -> Unit,
    onFix: (PlanEntry) -> Unit,
    onCalendar: () -> Unit,
) {
    val today = LocalDate.now()
    val weekStart =
        today.with(
            java.time.temporal.TemporalAdjusters
                .previousOrSame(java.time.DayOfWeek.MONDAY),
        )
    val recorded = lectures.associateBy { it.number }
    LazyColumn(contentPadding = PaddingValues(horizontal = TwoBitsSpacing.screenH, vertical = TwoBitsSpacing.screenV), verticalArrangement = Arrangement.spacedBy(TwoBitsSpacing.item)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(TwoBitsSpacing.item)) {
                Button(onClick = onShoot, enabled = !reading) { Text(if (plan.isEmpty()) "Photograph the syllabus" else "New syllabus photo") }
                OutlinedButton(onClick = onPick, enabled = !reading) { Text("Choose") }
            }
        }
        if (reading) item { Text("Reading the syllabus…") }
        if (plan.isEmpty() && !reading) {
            item {
                EmptyText(
                    "Photograph the schedule in your syllabus. Ruled lays out every class, exam and due date, and a recording made on a class day files itself under that lecture.",
                )
            }
        } else if (plan.isNotEmpty()) {
            item { OutlinedButton(onClick = onCalendar, modifier = Modifier.fillMaxWidth()) { Text("Add to calendar") } }
            items(plan, key = { it.id }) { entry ->
                val day = LocalDate.ofEpochDay(entry.epochDay)
                val thisWeek = !day.isBefore(weekStart) && day.isBefore(weekStart.plusWeeks(1))
                val lecture = entry.lecture?.let { recorded[it] }
                Row(Modifier.fillMaxWidth().clickable { onFix(entry) }.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(TwoBitsSpacing.screenV)) {
                    Column(Modifier.width(PLAN_DATE_WIDTH)) {
                        Text(dayLabel(entry.epochDay), style = MaterialTheme.typography.labelLarge, fontWeight = if (thisWeek) FontWeight.Bold else FontWeight.Normal)
                        if (thisWeek) Text("this week", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(entry.title, fontWeight = if (entry.kind == PlanKind.EXAM) FontWeight.SemiBold else FontWeight.Normal)
                        val detail =
                            when {
                                lecture != null -> "Recorded"
                                entry.kind == PlanKind.EXAM -> "Exam"
                                entry.kind == PlanKind.DUE -> "Due"
                                entry.kind == PlanKind.READING -> "Reading"
                                else -> null
                            }
                        detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
            item { EmptyText("Tap a line to fix its date.") }
        }
    }
}

/** The plan read off the syllabus, shown before anything is saved. */
@Composable
private fun PlanCheckDialog(
    plan: SyllabusPlan,
    replacing: Boolean,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
) {
    val days = plan.meets.joinToString(" and ") { it.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault()) }
    AlertDialog(
        onDismissRequest = onDiscard,
        title = { Text(plan.course.ifBlank { "Course plan" }) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    listOfNotNull(
                        days.takeIf { it.isNotBlank() },
                        plan.weeks.takeIf { it > 0 }?.let { "$it weeks" },
                        "${plan.classes} classes",
                        plan.exams.takeIf { it > 0 }?.let { "$it exams" },
                    ).joinToString(" · "),
                    fontWeight = FontWeight.SemiBold,
                )
                plan.lines.filter { it.kind != PlanKind.CLASS }.take(PLAN_PREVIEW).forEach { line ->
                    Text("${dayLabel(line.day.toEpochDay())}: ${line.title}", style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    "Check the dates against the syllabus. You can fix any of them after saving." + if (replacing) " This replaces the plan you have." else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onSave) { Text("Save plan") } },
        dismissButton = { TextButton(onClick = onDiscard) { Text("Discard") } },
    )
}

private val PLAN_DATE_WIDTH = 84.dp
private const val PLAN_PREVIEW = 8
