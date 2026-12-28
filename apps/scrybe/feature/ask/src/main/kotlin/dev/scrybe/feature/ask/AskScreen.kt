package dev.scrybe.feature.ask

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.QuestionAnswer
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.twobits.design.components.ResizeWindowForKeyboard
import com.twobits.design.components.TwoBitsTopAppBar
import dev.scrybe.core.ask.AskAddedTask
import dev.scrybe.core.ask.AskAnswer
import dev.scrybe.core.ask.AskCitation
import dev.scrybe.core.ask.AskResult
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Ask your recordings: type a question, and an agent searches and reads the person's transcripts
 * and tasks, then answers with numbered citations. Tapping a citation opens that recording.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AskScreen(
    onNavigateBack: () -> Unit,
    onOpenRecording: (String) -> Unit,
    viewModel: AskViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    var question by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(state.exchanges.size) {
        if (state.exchanges.isNotEmpty()) listState.animateScrollToItem(state.exchanges.lastIndex)
    }

    fun submit() {
        if (question.isNotBlank() && !state.isRunning) {
            viewModel.ask(question)
            question = ""
        }
    }

    ResizeWindowForKeyboard()
    Scaffold(
        topBar = {
            TwoBitsTopAppBar(
                title = "Ask your recordings",
                subtitle = "Answers come with the recordings they're from",
                onNavigateBack = onNavigateBack,
                actions = {
                    // Follow-ups carry the conversation so far; this starts over without it.
                    if (state.exchanges.isNotEmpty()) {
                        TextButton(onClick = viewModel::newConversation) { Text("New conversation") }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    // The bar insets are in padding already; without this, imePadding adds the nav bar again.
                    .consumeWindowInsets(padding)
                    .imePadding(),
        ) {
            if (state.exchanges.isEmpty()) {
                AskSuggestions(
                    modifier = Modifier.weight(1f),
                    onPick = { question = it },
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(16.dp),
                ) {
                    items(state.exchanges, key = { it.id }) { exchange ->
                        ExchangeItem(exchange, onOpenRecording)
                    }
                }
            }
            HorizontalDivider()
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = question,
                        onValueChange = { question = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("What did we decide about…") },
                        enabled = state.canAsk,
                        maxLines = 4,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { submit() }),
                    )
                    Spacer(Modifier.width(8.dp))
                    if (state.isRunning) {
                        IconButton(onClick = viewModel::stop) {
                            Icon(Icons.Filled.Stop, contentDescription = "Stop")
                        }
                    } else {
                        IconButton(onClick = { submit() }, enabled = state.canAsk && question.isNotBlank()) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Ask")
                        }
                    }
                }
                state.routeLabel?.let { label ->
                    Text(
                        label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AskSuggestions(
    modifier: Modifier,
    onPick: (String) -> Unit,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Filled.QuestionAnswer,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Text("Ask about anything you've recorded", style = MaterialTheme.typography.titleMedium)
        Text(
            "Ask searches your transcripts and tasks, then answers with links to the moments it used.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SUGGESTIONS.forEach { suggestion ->
            SuggestionChip(onClick = { onPick(suggestion) }, label = { Text(suggestion) })
        }
    }
}

@Composable
private fun ExchangeItem(
    exchange: AskExchange,
    onOpenRecording: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.align(Alignment.End),
        ) {
            Text(
                exchange.question,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        val result = exchange.result
        when {
            exchange.failure != null -> {
                Text(exchange.failure, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }

            result == null -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        exchange.progress ?: "Working",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            else -> {
                AnswerCard(result, exchange.proRunsLeft, onOpenRecording)
            }
        }
    }
}

@Composable
private fun AnswerCard(
    result: AskResult,
    proRunsLeft: Int?,
    onOpenRecording: (String) -> Unit,
) {
    var showSteps by remember { mutableStateOf(false) }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val answer = result.answer
            if (answer == null) {
                Text(result.error ?: "Ask couldn't answer that.", color = MaterialTheme.colorScheme.error)
            } else {
                Text(answer.text, style = MaterialTheme.typography.bodyLarge)
                if (answer.citations.isNotEmpty()) Citations(answer, onOpenRecording)
            }
            if (result.addedTasks.isNotEmpty()) AddedTasks(result.addedTasks, onOpenRecording)
            TextButton(onClick = { showSteps = !showSteps }, contentPadding = PaddingValues(0.dp)) {
                Text("How I checked")
                Icon(if (showSteps) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null)
            }
            if (showSteps) {
                result.trace.forEach { step ->
                    Text(
                        "\u2022 ${step.label}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (step.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val cost = "%.3f".format(Locale.US, result.costUsd)
                val runs = proRunsLeft?.let { " \u00b7 $it Pro questions left this month" }.orEmpty()
                Text(
                    "${result.modelTurns} model steps \u00b7 ${result.toolCalls} lookups \u00b7 about \$$cost$runs",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** The tasks this answer added, so every change Ask made is in plain view. */
@Composable
private fun AddedTasks(
    tasks: List<AskAddedTask>,
    onOpenRecording: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            if (tasks.size == 1) "Added 1 task" else "Added ${tasks.size} tasks",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        tasks.forEach { task ->
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().clickable { onOpenRecording(task.recordingId) },
            ) {
                Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.TaskAlt, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(task.text, style = MaterialTheme.typography.bodyMedium)
                        val details = listOfNotNull(task.assignee, task.dueLabel, "from ${task.recordingTitle}").joinToString(" \u00b7 ")
                        Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun Citations(
    answer: AskAnswer,
    onOpenRecording: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        answer.citations.forEachIndexed { index, citation ->
            CitationRow(index + 1, citation, onClick = { onOpenRecording(citation.recordingId) })
        }
    }
}

@Composable
private fun CitationRow(
    number: Int,
    citation: AskCitation,
    onClick: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("[$number]", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
                if (citation.isTask) {
                    Icon(Icons.Filled.TaskAlt, contentDescription = "Task", modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    citationHeading(citation),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                "\u201c${citation.quote}\u201d",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

internal fun citationHeading(
    citation: AskCitation,
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    val title = citation.recordingTitle.ifBlank { "Untitled recording" }
    val date =
        citation.recordedAtMs
            .takeIf { it > 0L }
            ?.let { CITATION_DATE.format(Instant.ofEpochMilli(it).atZone(zone)) }
    val at = citation.startMs?.let { "about ${clockLabel(it)}" }
    return listOfNotNull(title, date, at).joinToString(" \u00b7 ")
}

internal fun clockLabel(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(Locale.US, h, m, s) else "%d:%02d".format(Locale.US, m, s)
}

private val CITATION_DATE = DateTimeFormatter.ofPattern("MMM d", Locale.US)

private val SUGGESTIONS =
    listOf(
        "What did we decide in my last meeting?",
        "What tasks are still open from this week?",
        "When did I last talk about the budget?",
    )
