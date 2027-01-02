package com.twobits.ruled.ui.page

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import com.twobits.design.TwoBitsSpacing
import com.twobits.design.components.TwoBitsTopAppBar
import com.twobits.items.crop.PhotoStrip
import com.twobits.ruled.data.Lecture
import com.twobits.ruled.data.PagePhoto
import com.twobits.ruled.data.RuledRepository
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

data class PageState(
    val page: PagePhoto? = null,
    val coveredBy: Lecture? = null,
    val rereading: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class PageViewModel
    @Inject
    constructor(
        handle: SavedStateHandle,
        private val repository: RuledRepository,
    ) : ViewModel() {
        private val pageId: Long = handle["pageId"] ?: 0L
        private val page = repository.observePage(pageId)
        private val work = MutableStateFlow(false to (null as String?))

        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        val state: StateFlow<PageState> =
            combine(page, page.flatMapLatest { p -> p?.coveredByLectureId?.let { repository.observeLecture(it) } ?: flowOf(null) }, work) { p, l, w ->
                PageState(p, l, w.first, w.second)
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PageState())

        /** The photo was cropped: read the page again from the new frame. */
        fun recrop(path: String) {
            if (work.value.first) return
            work.value = true to null
            viewModelScope.launch {
                val failure = runCatching { repository.recropPage(pageId, path) }.exceptionOrNull()
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                work.value = false to failure?.let { "Couldn't read the page again: ${it.message ?: it.javaClass.simpleName}" }
            }
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageScreen(
    onBack: () -> Unit,
    onOpenLecture: (Long) -> Unit,
    viewModel: PageViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val page = state.page
    val hints =
        page
            ?.hints
            ?.lines()
            ?.filter { it.isNotBlank() }
            .orEmpty()
    // Hints come one at a time; the full answer only after trying them, or on purpose.
    var shown by rememberSaveable { mutableIntStateOf(1) }
    var answer by rememberSaveable { mutableStateOf(false) }
    Scaffold(topBar = { TwoBitsTopAppBar(title = "Page help", onNavigateBack = onBack) }) { padding ->
        if (page == null) return@Scaffold
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = TwoBitsSpacing.screenH, vertical = TwoBitsSpacing.screenV),
            verticalArrangement = Arrangement.spacedBy(TwoBitsSpacing.screenV),
        ) {
            item {
                Text("Hints first", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text(page.title.ifBlank { "Page" }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            }
            item {
                PhotoStrip(
                    paths = listOf(page.photoPath),
                    onCropped = { _, path -> viewModel.recrop(path) },
                    thumbSize = 160.dp,
                    showHint = false,
                )
                Text(
                    "Tap the photo to crop it; the page is read again from the new frame.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.rereading) LinearProgressIndicator(Modifier.fillMaxWidth())
                state.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
            if (page.problem.isNotBlank()) {
                item { Card { Text(page.problem, Modifier.padding(14.dp), style = MaterialTheme.typography.bodyLarge) } }
            }
            state.coveredBy?.let { lecture ->
                item {
                    Text(
                        "Covered in lecture ${lecture.number}" +
                            page.coveredNote
                                .takeIf { it.isNotBlank() }
                                ?.let { ": $it" }
                                .orEmpty(),
                        Modifier.clickable { onOpenLecture(lecture.id) },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            itemsIndexed(hints.take(shown)) { index, hint ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(TwoBitsSpacing.screenV), verticalAlignment = Alignment.Top) {
                        Text("${index + 1}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                        Text(hint, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(TwoBitsSpacing.item)) {
                    if (shown < hints.size) {
                        Button(onClick = { shown++ }, modifier = Modifier.fillMaxWidth()) { Text("Next hint") }
                    }
                    if (page.answer.isNotBlank()) {
                        if (answer) {
                            Card { Text(page.answer, Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium) }
                        } else {
                            if (shown < hints.size) {
                                Text(
                                    "The full answer stays hidden until you've tried.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            OutlinedButton(onClick = { answer = true }, modifier = Modifier.fillMaxWidth()) { Text("Show the full answer") }
                        }
                    }
                }
            }
        }
    }
}
