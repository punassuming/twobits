package com.twobits.hoardr.ui.types

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.twobits.items.FieldDef
import com.twobits.items.FieldKind
import com.twobits.items.ItemType
import com.twobits.items.ViewKind

/** The item types (canvas "Item types"): each with its fields and how many items use it. */
@Composable
fun TypesScreen(
    onBack: () -> Unit,
    onOpenType: (String?) -> Unit,
    onDescribe: () -> Unit,
    viewModel: TypesViewModel = hiltViewModel(),
) {
    val types by viewModel.types.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Item types") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text(
                    "Each type sets its own fields, where values come from and how it's shown. Items of every type still share one search and one total.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(types, key = { it.type.id }) { entry ->
                Card(
                    modifier = Modifier.fillMaxWidth().clickable { onOpenType(entry.type.id) },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                ) {
                    Row(Modifier.padding(14.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(entry.type.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text(typeSummary(entry.type), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("${entry.count}", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onDescribe) { Text("Describe a new type") }
                    OutlinedButton(onClick = { onOpenType(null) }) { Text("Build one by hand") }
                }
            }
        }
    }
}

internal fun typeSummary(type: ItemType): String =
    listOfNotNull(
        "${type.fields.size} fields",
        type.views.firstOrNull()?.kind,
        if ("barcode" in type.capture) "barcode" else null,
        if (type.value == null) "no values" else null,
    ).joinToString(" · ")

/** Describe what you collect; the agent drafts a type as a card, saved only on Create (canvas "New item type"). */
@Composable
fun NewTypeScreen(
    onBack: () -> Unit,
    onEditFirst: (String) -> Unit,
    viewModel: TypesViewModel = hiltViewModel(),
) {
    val proposal by viewModel.proposal.collectAsStateWithLifecycle()
    val thinking by viewModel.thinking.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val strays by viewModel.strays.collectAsStateWithLifecycle()
    val moveStrays by viewModel.moveStrays.collectAsStateWithLifecycle()
    var text by remember { mutableStateOf("") }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("New item type") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("What do you collect, and what do you want to keep track of?") },
                    placeholder = { Text("I collect film cameras. I want brand, model, lens mount, if the shutter works, and what I paid.") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                )
                Button(onClick = { viewModel.describe(text) }, enabled = text.isNotBlank() && !thinking) { Text(if (proposal == null) "Draft a type" else "Change something") }
            }
            if (thinking) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            message?.let { item { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) } }
            proposal?.let { draft ->
                val type = draft.type
                if (draft.note.isNotBlank()) item { Text(draft.note, style = MaterialTheme.typography.bodyMedium) }
                if (type != null) {
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(type.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(draft.changes?.let { "Changes an existing type: $it" } ?: typeSummary(type), style = MaterialTheme.typography.bodySmall)
                                type.fields.forEach { Text("${it.label} · ${kindLabel(it.kind)}", style = MaterialTheme.typography.bodyMedium) }
                                type.value?.match?.firstOrNull()?.let { match ->
                                    Text("Value from ${type.value?.sources?.joinToString()?.replace('_', ' ')}, matched on ${match.joinToString(" + ")}.", style = MaterialTheme.typography.bodySmall)
                                }
                                if (draft.problems.isNotEmpty()) {
                                    Text("Needs a fix before it can be created: ${draft.problems.joinToString("; ")}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { viewModel.create(onBack) }, enabled = draft.problems.isEmpty()) { Text("Create type") }
                                    OutlinedButton(onClick = { viewModel.editFirst()?.let(onEditFirst) }) { Text("Edit first") }
                                }
                            }
                        }
                    }
                    if (strays.isNotEmpty()) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Also from your photos", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "I found ${strays.size} in Unsorted that look like ${type.name.lowercase()}: " +
                                        strays.take(STRAY_NAMES).joinToString { it.name } + if (strays.size > STRAY_NAMES) ", and more." else ".",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    androidx.compose.material3.Checkbox(checked = moveStrays, onCheckedChange = { viewModel.moveStrays.value = it })
                                    Text("Move them into ${type.name} when it's created")
                                }
                            }
                        }
                    }
                } else if (draft.problems.isNotEmpty()) {
                    item { Text(draft.problems.joinToString("; "), color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
}

private const val STRAY_NAMES = 3

internal fun kindLabel(kind: String): String =
    when (kind) {
        FieldKind.YES_NO -> "yes/no"
        else -> kind
    }

/** Builds or edits a type by hand (canvas "Edit a type"). */
@Composable
fun TypeEditorScreen(
    typeId: String?,
    onBack: () -> Unit,
    viewModel: TypesViewModel = hiltViewModel(),
) {
    LaunchedEffect(typeId) { viewModel.loadEditor(typeId) }
    val editing by viewModel.editing.collectAsStateWithLifecycle()
    val problems by viewModel.editorProblems.collectAsStateWithLifecycle()
    var addingField by remember { mutableStateOf(false) }
    val type = editing
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(type?.name?.ifBlank { "New type" } ?: "") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = {
                    if (typeId != null) IconButton(onClick = { viewModel.deleteType(onBack) }) { Icon(Icons.Default.Delete, contentDescription = "Delete type") }
                    TextButton(onClick = { viewModel.saveEditor(onBack) }) { Text("Save") }
                },
            )
        },
    ) { padding ->
        if (type == null) return@Scaffold
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                OutlinedTextField(value = type.name, onValueChange = { name -> viewModel.editType { it.copy(name = name) } }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            item { Text("Fields", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold) }
            items(type.fields, key = { it.key }) { field ->
                Row {
                    OutlinedTextField(
                        value = field.label,
                        onValueChange = { label -> viewModel.editType { t -> t.copy(fields = t.fields.map { if (it.key == field.key) it.copy(label = label) else it }) } },
                        label = { Text(kindLabel(field.kind) + if (field.choices.isNotEmpty()) ": " + field.choices.joinToString() else "") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { viewModel.editType { t -> t.copy(fields = t.fields.filterNot { it.key == field.key }) } }) {
                        Icon(Icons.Default.Delete, contentDescription = "Remove ${field.label}")
                    }
                }
            }
            item { TextButton(onClick = { addingField = true }) { Text("Add a field") } }
            item {
                Text("Shows as", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ViewKind.all.forEach { kind ->
                        FilterChip(
                            selected = type.views.firstOrNull()?.kind == kind,
                            onClick = { viewModel.editType { t -> t.copy(views = listOf((t.views.firstOrNull() ?: com.twobits.items.ViewSpec()).copy(kind = kind))) } },
                            label = { Text(kind) },
                        )
                    }
                }
                Text("Grouped by", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (listOf("" to "nothing") + type.fields.filter { it.kind == FieldKind.CHOICE || it.kind == FieldKind.LOCATION || it.kind == FieldKind.TEXT }.map { it.key to it.label })
                        .forEach { (key, label) ->
                            FilterChip(
                                selected = (type.views.firstOrNull()?.groupBy ?: "") == key,
                                onClick = { viewModel.editType { t -> t.copy(views = listOf((t.views.firstOrNull() ?: com.twobits.items.ViewSpec()).copy(groupBy = key))) } },
                                label = { Text(label) },
                            )
                        }
                }
            }
            if (problems.isNotEmpty()) item { Text(problems.joinToString("; "), color = MaterialTheme.colorScheme.error) }
        }
    }
    if (addingField) {
        FieldDialog(existing = type?.fields.orEmpty(), onAdd = {
            viewModel.addField(it)
            addingField = false
        }, onDismiss = { addingField = false })
    }
}

@Composable
private fun FieldDialog(
    existing: List<FieldDef>,
    onAdd: (FieldDef) -> Unit,
    onDismiss: () -> Unit,
) {
    var label by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(FieldKind.TEXT) }
    var choices by remember { mutableStateOf("") }
    val key = idFrom(label).let { base -> if (existing.any { it.key == base }) "${base}_2" else base }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New field") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("Label") }, singleLine = true)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(FieldKind.TEXT, FieldKind.NUMBER, FieldKind.MONEY, FieldKind.DATE, FieldKind.CHOICE, FieldKind.YES_NO, FieldKind.LOCATION, FieldKind.BARCODE)
                        .forEach { option -> FilterChip(selected = kind == option, onClick = { kind = option }, label = { Text(kindLabel(option)) }) }
                }
                if (kind == FieldKind.CHOICE) OutlinedTextField(value = choices, onValueChange = { choices = it }, label = { Text("Choices, separated by commas") })
            }
        },
        confirmButton = {
            Button(
                onClick = { onAdd(FieldDef(key, label.trim(), kind, choices = choices.split(',').map { it.trim() }.filter { it.isNotBlank() })) },
                enabled = label.isNotBlank() && (kind != FieldKind.CHOICE || choices.isNotBlank()),
            ) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
