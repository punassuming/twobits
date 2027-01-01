package com.twobits.hoardr.ui.item

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.twobits.appkit.ai.AiRouter
import com.twobits.appkit.ai.NoAiSourceException
import com.twobits.appkit.app.TwoBitsApps
import com.twobits.appkit.app.sendToApp
import com.twobits.appkit.chat.ChatField
import com.twobits.appkit.chat.ChatSubject
import com.twobits.appkit.chat.FieldChange
import com.twobits.appkit.chat.ItemChatSession
import com.twobits.appkit.chat.ItemChatStore
import com.twobits.appkit.chat.conditionChatField
import com.twobits.appkit.chat.toChatField
import com.twobits.appkit.ui.ItemChatDialog
import com.twobits.hoardr.data.HoardItem
import com.twobits.hoardr.data.HoardrRepository
import com.twobits.hoardr.data.ValuePoint
import com.twobits.hoardr.domain.encodeFields
import com.twobits.hoardr.domain.fields
import com.twobits.hoardr.domain.photos
import com.twobits.hoardr.domain.valueSources
import com.twobits.hoardr.domain.withPhotoAt
import com.twobits.hoardr.pro.HoardrJobs
import com.twobits.items.ItemCondition
import com.twobits.items.ItemType
import com.twobits.items.Money
import com.twobits.items.crop.PhotoStrip
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject

data class ItemState(
    val item: HoardItem? = null,
    val type: ItemType? = null,
    val history: List<ValuePoint> = emptyList(),
)

@HiltViewModel
class ItemViewModel
    @Inject
    constructor(
        private val repository: HoardrRepository,
        private val ai: AiRouter,
        private val chatStore: ItemChatStore,
    ) : ViewModel() {
        private val id = MutableStateFlow(-1L)

        /** Tell me more for the open item, as in Shelf Snap. */
        val chat = MutableStateFlow<ItemChatSession?>(null)
        val refreshing = MutableStateFlow(false)
        val message = MutableStateFlow<String?>(null)

        @OptIn(ExperimentalCoroutinesApi::class)
        val state: StateFlow<ItemState> =
            id
                .flatMapLatest { itemId ->
                    combine(repository.observeItem(itemId), repository.observeTypes(), repository.observeValuePoints(itemId)) { item, types, points ->
                        ItemState(item, types.firstOrNull { it.id == item?.typeId }, points)
                    }
                }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), ItemState())

        fun load(itemId: Long) {
            if (id.value == itemId) return
            id.value = itemId
            chat.value =
                ItemChatSession(
                    scope = viewModelScope,
                    store = chatStore,
                    appName = "Hoardr",
                    key = "hoardr-item-$itemId",
                    adapter = { ai.agent(HoardrJobs.ITEM_CHAT) },
                    subject = { state.value.item?.let { chatSubject(it, state.value.type) } },
                    apply = { changes -> state.value.item?.let { repository.updateItem(applyChat(it, changes)) } },
                )
        }

        fun update(change: (HoardItem) -> HoardItem) {
            val item = state.value.item ?: return
            viewModelScope.launch { repository.updateItem(change(item)) }
        }

        fun setField(
            key: String,
            value: String,
        ) {
            val item = state.value.item ?: return
            viewModelScope.launch { repository.setField(item, key, value) }
        }

        fun refreshValue() {
            val itemId = id.value
            refreshing.value = true
            message.value = null
            viewModelScope.launch {
                try {
                    message.value = repository.refreshValue(itemId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: NoAiSourceException) {
                    message.value = e.message
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    message.value = "Couldn't look the value up: ${e.message ?: e.javaClass.simpleName}"
                } finally {
                    refreshing.value = false
                }
            }
        }

        val boxes: StateFlow<List<HoardItem>> = repository.observeBoxes().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), emptyList())

        fun setBox(boxId: Long?) {
            val item = state.value.item ?: return
            viewModelScope.launch { repository.putInBox(item, boxId) }
        }

        fun setAlert(above: Double?) {
            val item = state.value.item ?: return
            viewModelScope.launch { repository.setAlert(item, above) }
        }

        /** The item's photos as content links Shelf Snap can open. */
        fun photoUris(context: android.content.Context): List<android.net.Uri> =
            state.value.item
                ?.photos()
                .orEmpty()
                .mapNotNull { path ->
                    runCatching {
                        androidx.core.content.FileProvider
                            .getUriForFile(context, repository.fileAuthority, File(path))
                    }.getOrNull()
                }

        fun delete(onDone: () -> Unit) {
            val item = state.value.item ?: return onDone()
            viewModelScope.launch {
                repository.deleteItem(item)
                chat.value?.clear()
                onDone()
            }
        }

        private companion object {
            const val STOP_MS = 5_000L
        }
    }

/** One item (canvas "Hoardr item"): photos, the type's fields, condition, where it is and its value. */
@Composable
fun ItemScreen(
    itemId: Long,
    onBack: () -> Unit,
    onOpenAiSettings: () -> Unit = {},
    viewModel: ItemViewModel = hiltViewModel(),
) {
    LaunchedEffect(itemId) { viewModel.load(itemId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Pair<String, String>?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var settingAlert by remember { mutableStateOf(false) }
    var choosingBox by remember { mutableStateOf(false) }
    val boxes by viewModel.boxes.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val item = state.item
    var chatting by rememberSaveable { mutableStateOf(false) }
    val chat by viewModel.chat.collectAsStateWithLifecycle()
    chat?.takeIf { chatting && item != null }?.let { session ->
        val chatState by session.state.collectAsStateWithLifecycle()
        ItemChatDialog(
            itemName = item?.name.orEmpty(),
            state = chatState,
            onSend = session::send,
            onUndo = session::undo,
            onClear = session::clear,
            onOpenSettings = {
                chatting = false
                onOpenAiSettings()
            },
            onDismiss = { chatting = false },
        )
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(item?.name.orEmpty()) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = {
                    IconButton(onClick = { chatting = true }) { Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = "Tell me more") }
                    IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, contentDescription = "Delete item") }
                },
            )
        },
    ) { padding ->
        if (item == null) return@Scaffold
        val fields = item.fields()
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val photos = item.photos()
            if (photos.isNotEmpty()) {
                item {
                    PhotoStrip(
                        paths = photos,
                        onCropped = { index, path -> viewModel.update { it.withPhotoAt(index, path) } },
                        thumbSize = 140.dp,
                    )
                }
            }
            item { Text("${state.type?.name ?: item.typeId} · ${photos.size} photos", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
            item { FieldRow("Name", item.name) { editing = "name" to item.name } }
            state.type?.fields?.forEach { field ->
                item(key = field.key) {
                    val shown = fields[field.key].orEmpty() + if (field.unit.isNotBlank() && !fields[field.key].isNullOrBlank()) " ${field.unit}" else ""
                    FieldRow(field.label, shown) { editing = field.key to fields[field.key].orEmpty() }
                }
            }
            item { FieldRow("Location", item.location) { editing = "location" to item.location } }
            if (item.typeId != "boxes") {
                item {
                    val box = boxes.firstOrNull { it.id == item.boxId }
                    FieldRow("Packed in", box?.name.orEmpty()) { choosingBox = true }
                }
            }
            item { FieldRow("Notes", item.notes) { editing = "notes" to item.notes } }
            item {
                Text("Condition", style = MaterialTheme.typography.labelMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ItemCondition.entries.forEach { option ->
                        FilterChip(
                            selected = item.condition == option.wireId,
                            onClick = { viewModel.update { it.copy(condition = option.wireId) } },
                            label = { Text(option.label) },
                        )
                    }
                }
            }
            if (state.type?.value != null) {
                item {
                    ValueCard(
                        item = item,
                        history = state.history,
                        refreshing = refreshing,
                        message = message,
                        onRefresh = viewModel::refreshValue,
                        onAlert = { settingAlert = true },
                        onSell = { sendToApp(context, TwoBitsApps.SHELF_SNAP, item.name, viewModel.photoUris(context)) },
                    )
                }
                val sources = item.valueSources()
                if (sources.isNotEmpty()) {
                    item { Text("Listings the value came from", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold) }
                    items(sources, key = { it.url }) { source -> SourceRow(source) { uriHandler.openUri(source.url) } }
                }
            }
        }
    }
    editing?.let { (key, value) ->
        EditDialog(
            label = if (key in CORE_LABELS) CORE_LABELS.getValue(key) else state.type?.field(key)?.label ?: key,
            start = value,
            choices =
                state.type
                    ?.field(key)
                    ?.choices
                    .orEmpty(),
            onSave = { text ->
                when (key) {
                    "name" -> viewModel.update { it.copy(name = text.ifBlank { it.name }) }
                    "location" -> viewModel.update { it.copy(location = text) }
                    "notes" -> viewModel.update { it.copy(notes = text) }
                    else -> viewModel.setField(key, text)
                }
                editing = null
            },
            onDismiss = { editing = null },
        )
    }
    if (choosingBox) {
        AlertDialog(
            onDismissRequest = { choosingBox = false },
            title = { Text("Packed in") },
            text = {
                Column {
                    if (boxes.isEmpty()) Text("No boxes yet. Add one from Boxes on the collection screen.")
                    boxes.forEach { box ->
                        TextButton(onClick = {
                            viewModel.setBox(box.id)
                            choosingBox = false
                        }) { Text(box.name + (box.fields()["room"]?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.setBox(null)
                    choosingBox = false
                }) { Text("Not in a box") }
            },
            dismissButton = { TextButton(onClick = { choosingBox = false }) { Text("Cancel") } },
        )
    }
    if (settingAlert && item != null) {
        AlertAmountDialog(
            start = item.alertAbove,
            onSave = { amount ->
                viewModel.setAlert(amount)
                if (amount != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                    askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }
                settingAlert = false
            },
            onDismiss = { settingAlert = false },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this item?") },
            text = { Text("Its photos are removed from Hoardr too, unless another item shares them.") },
            confirmButton = { TextButton(onClick = { viewModel.delete(onBack) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Keep") } },
        )
    }
}

private val CORE_LABELS = mapOf("name" to "Name", "location" to "Location", "notes" to "Notes")

@Composable
private fun FieldRow(
    label: String,
    value: String,
    onClick: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value.ifBlank { "Add" }, style = MaterialTheme.typography.bodyLarge, color = if (value.isBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
        HorizontalDivider(Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun ValueCard(
    item: HoardItem,
    history: List<ValuePoint>,
    refreshing: Boolean,
    message: String?,
    onRefresh: () -> Unit,
    onAlert: () -> Unit,
    onSell: () -> Unit,
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Estimated value", style = MaterialTheme.typography.labelLarge)
            Text(item.value?.let(Money::format) ?: "Not looked up", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            valueChange(history)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium) }
            if (item.valueLow != null && item.valueHigh != null) Text("range ${Money.range(item.valueLow, item.valueHigh)}", style = MaterialTheme.typography.bodyMedium)
            if (item.valueBasis.isNotBlank()) Text(item.valueBasis, style = MaterialTheme.typography.bodySmall)
            if (item.valueCheckedAt > 0L) {
                Text("Checked ${DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(item.valueCheckedAt))}", style = MaterialTheme.typography.bodySmall)
            }
            item.alertAbove?.let { Text("Alert when it passes ${Money.format(it)}", style = MaterialTheme.typography.bodySmall) }
            if (refreshing) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("Reading listings in the app's browser…", style = MaterialTheme.typography.bodySmall)
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onRefresh, enabled = !refreshing) { Text("Refresh value") }
                TextButton(onClick = onAlert) { Text(if (item.alertAbove == null) "Alert me" else "Change alert") }
                TextButton(onClick = onSell) { Text("Sell with Shelf Snap") }
            }
        }
    }
}

/** "up $35 since Jun 2026", from the first value in the item's history to its latest. */
internal fun valueChange(history: List<ValuePoint>): String? {
    if (history.size < 2) return null
    val first = history.first()
    val diff = history.last().value - first.value
    if (kotlin.math.abs(diff) < 0.5) return null
    val since = java.text.SimpleDateFormat("MMM yyyy", java.util.Locale.US).format(Date(first.at))
    return "${if (diff > 0) "up" else "down"} ${Money.format(kotlin.math.abs(diff))} since $since"
}

@Composable
private fun SourceRow(
    source: com.twobits.appkit.value.MarketListing,
    onOpen: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 4.dp)) {
        Text(source.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
        Text(
            "${Money.format(source.price)} · ${source.market} · ${if (source.sold) "sold" else "for sale"}" + (source.condition?.let { " · $it" } ?: ""),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider(Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun AlertAmountDialog(
    start: Double?,
    onSave: (Double?) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(start?.let { "%.0f".format(it) }.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Alert me when the value passes") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = text, onValueChange = { text = it.filter { c -> c.isDigit() || c == '.' } }, prefix = { Text("$") }, singleLine = true)
                Text("Hoardr looks the value up again about once a week while the app is open.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text.toDoubleOrNull()) }, enabled = text.toDoubleOrNull() != null) { Text("Save") } },
        dismissButton = {
            Row {
                if (start != null) TextButton(onClick = { onSave(null) }) { Text("Turn off") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@Composable
private fun EditDialog(
    label: String,
    start: String,
    choices: List<String>,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(start) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(label) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (choices.isNotEmpty()) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        choices.forEach { choice -> FilterChip(selected = text == choice, onClick = { text = choice }, label = { Text(choice) }) }
                    }
                }
                OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = label != "Notes", modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { Button(onClick = { onSave(text.trim()) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** The item as Tell me more sees it: its name, its type's fields, condition, location and notes. */
internal fun chatSubject(
    item: HoardItem,
    type: ItemType?,
): ChatSubject {
    val fields = item.fields()
    return ChatSubject(
        name = item.name,
        fields =
            listOf(ChatField("name", "Name", item.name, "Short name, like 'Pyrex 443 mixing bowl, Primary yellow'")) +
                type
                    ?.fields
                    .orEmpty()
                    .filter { it.key !in ITEM_KEYS }
                    .map { it.toChatField(fields[it.key].orEmpty()) } +
                listOf(
                    conditionChatField(item.condition),
                    ChatField("location", "Location", item.location, "Where it is kept"),
                    ChatField("notes", "Notes", item.notes, "Free notes; add to what's there"),
                ),
        context = "Type: ${type?.name ?: item.typeId}",
    )
}

/** The item's own fields in the chat; a type field with one of these keys would clash, so it's left out. */
private val ITEM_KEYS = setOf("name", "condition", "location", "notes")

/** [changes] from the chat written onto [item]. */
internal fun applyChat(
    item: HoardItem,
    changes: List<FieldChange>,
): HoardItem {
    var out = item
    val fields = item.fields().toMutableMap()
    changes.forEach { change ->
        when (change.key) {
            "name" -> out = out.copy(name = change.after.ifBlank { out.name })
            "condition" -> out = out.copy(condition = change.after)
            "location" -> out = out.copy(location = change.after)
            "notes" -> out = out.copy(notes = change.after)
            else -> fields[change.key] = change.after
        }
    }
    return out.copy(fieldsJson = encodeFields(fields))
}
