package com.twobits.ruled.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.twobits.design.TwoBitsSpacing
import com.twobits.design.components.AppEmptyState
import com.twobits.design.components.AppSectionCard
import com.twobits.design.components.TwoBitsTopAppBar
import com.twobits.ruled.data.Course
import com.twobits.ruled.data.RuledRepository
import com.twobits.ruled.recording.LectureRecorder
import com.twobits.ruled.recording.RecorderState
import com.twobits.ruled.ui.common.dayLabel
import com.twobits.ruled.ui.common.lengthLabel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeState(
    val courses: List<Course> = emptyList(),
    val dueCount: Int = 0,
    val loaded: Boolean = false,
)

@HiltViewModel
class HomeViewModel
    @Inject
    constructor(
        private val repository: RuledRepository,
        recorder: LectureRecorder,
    ) : ViewModel() {
        val state: StateFlow<HomeState> =
            combine(repository.observeCourses(), repository.observeDue()) { courses, due -> HomeState(courses, due.size, true) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())
        val recording: StateFlow<RecorderState> = recorder.state

        fun addCourse(name: String) = viewModelScope.launch { if (name.isNotBlank()) repository.addCourse(name) }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenCourse: (Long) -> Unit,
    onReview: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val recording by viewModel.recording.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TwoBitsTopAppBar(title = "Ruled")
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { adding = true }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("New course") })
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = TwoBitsSpacing.screenH, vertical = TwoBitsSpacing.screenV),
            verticalArrangement = Arrangement.spacedBy(TwoBitsSpacing.screenV),
        ) {
            if (recording.recording) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TwoBitsSpacing.row)) {
                            Icon(Icons.Default.FiberManualRecord, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Text("Recording · ${lengthLabel(recording.elapsedMs)}", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            if (state.dueCount > 0) {
                item {
                    Card {
                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${state.dueCount} flashcards due", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text("Across all your courses", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Button(onClick = onReview) { Text("Review") }
                        }
                    }
                }
            }
            if (state.loaded && state.courses.isEmpty()) {
                item {
                    AppEmptyState(
                        icon = Icons.Default.School,
                        title = "Add your first course",
                        subtitle =
                            "Record a class and Ruled writes notes, flashcards and a quiz from it. Photograph homework and it gives hints " +
                                "that point back to the lecture, before the answer.",
                        modifier = Modifier.fillMaxWidth().padding(vertical = TwoBitsSpacing.section),
                    )
                }
            }
            items(state.courses, key = { it.id }) { course ->
                AppSectionCard(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).clickable { onOpenCourse(course.id) },
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Column {
                        Text(course.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        course.examEpochDay?.let {
                            Text("Exam ${dayLabel(it)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
    if (adding) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text("New course") },
            text = { OutlinedTextField(name, { name = it }, label = { Text("Name, e.g. Biology 101") }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    viewModel.addCourse(name)
                    adding = false
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } },
        )
    }
}
