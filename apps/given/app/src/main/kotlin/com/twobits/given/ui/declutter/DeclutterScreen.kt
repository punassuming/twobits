package com.twobits.given.ui.declutter

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.twobits.appkit.KitTasks
import com.twobits.appkit.ai.NoAiSourceException
import com.twobits.appkit.app.TwoBitsApps
import com.twobits.appkit.app.sendToApp
import com.twobits.appkit.ui.rememberTakePicture
import com.twobits.design.TwoBitsSpacing
import com.twobits.design.components.TwoBitsTopAppBar
import com.twobits.given.data.Decision
import com.twobits.given.data.DeclutterItem
import com.twobits.given.data.GivenRepository
import com.twobits.items.ItemCondition
import com.twobits.items.Money
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

@HiltViewModel
class DeclutterViewModel
    @Inject
    constructor(
        private val repository: GivenRepository,
        private val tasks: KitTasks,
    ) : ViewModel() {
        val items: StateFlow<List<DeclutterItem>> = repository.observeDeclutter().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
        val reading = MutableStateFlow(false)
        val message = MutableStateFlow<String?>(null)
        val needsAi = MutableStateFlow(false)

        /** The thing whose resale listings are being checked, if any. */
        val checking = MutableStateFlow<Long?>(null)
        private val decided = ArrayDeque<Long>()
        val fileAuthority: String get() = repository.fileAuthority

        fun newCameraFile(): File = repository.newCameraFile()

        fun taken(
            session: String,
            file: File,
        ) {
            reading.value = true
            message.value = null
            needsAi.value = false
            viewModelScope.launch {
                try {
                    tasks.track("Reading the photo") { repository.readForDeclutter(session.trim(), file) }
                } catch (e: CancellationException) {
                    // Cancelled from the footer: the photo was never read, so don't keep it.
                    withContext(NonCancellable) { repository.deletePhoto(file) }
                    throw e
                } catch (e: NoAiSourceException) {
                    needsAi.value = true
                    message.value = e.message
                    repository.deletePhoto(file)
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    message.value = "Couldn't read that photo: ${e.message ?: e.javaClass.simpleName}"
                    repository.deletePhoto(file)
                } finally {
                    reading.value = false
                }
            }
        }

        fun decide(
            item: DeclutterItem,
            decision: String,
        ) = viewModelScope.launch {
            repository.decide(item, decision)
            decided.addLast(item.id)
        }

        /** Takes back the last decision, so that thing comes up again. */
        fun undo() =
            viewModelScope.launch {
                val id = decided.removeLastOrNull() ?: return@launch
                items.value.firstOrNull { it.id == id }?.let { repository.decide(it, Decision.NONE) }
            }

        fun skip(item: DeclutterItem) = viewModelScope.launch { repository.dropDeclutter(item) }

        fun give(onCreated: (Long) -> Unit) = viewModelScope.launch { repository.giveDecluttered()?.let(onCreated) }

        fun handedOff(item: DeclutterItem) = viewModelScope.launch { repository.handedOff(item) }

        /** Checks sold listings for what [item] resells for; the gift value stays on thrift prices. */
        fun checkResale(item: DeclutterItem) {
            if (checking.value != null) return
            checking.value = item.id
            message.value = null
            needsAi.value = false
            viewModelScope.launch {
                try {
                    message.value = repository.checkResale(item)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: NoAiSourceException) {
                    needsAi.value = true
                    message.value = e.message
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    message.value = "Couldn't check listings: ${e.message ?: e.javaClass.simpleName}"
                } finally {
                    checking.value = null
                }
            }
        }

        /** Ends the session: anything not decided or not sent yet is dropped, with its photo. */
        fun endSession(onDone: () -> Unit) =
            viewModelScope.launch {
                items.value.forEach { repository.dropDeclutter(it) }
                decided.clear()
                onDone()
            }
    }

/** Keep, sell or give, one thing at a time (canvas "Declutter"). Both prices come from the same read. */
@Composable
fun DeclutterScreen(
    onOpenDropOff: (Long) -> Unit,
    onOpenAiSettings: () -> Unit,
    viewModel: DeclutterViewModel = hiltViewModel(),
) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    val reading by viewModel.reading.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val needsAi by viewModel.needsAi.collectAsStateWithLifecycle()
    val checking by viewModel.checking.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var session by rememberSaveable { mutableStateOf("") }
    var finishing by rememberSaveable { mutableStateOf(false) }
    var cameraPath by rememberSaveable { mutableStateOf<String?>(null) }
    val takePicture = rememberTakePicture { saved -> cameraPath?.takeIf { saved }?.let { viewModel.taken(session.ifBlank { items.firstOrNull()?.session.orEmpty() }, File(it)) } }
    val current = items.firstOrNull { it.decision == Decision.NONE }
    val keep = items.filter { it.decision == Decision.KEEP }
    val sell = items.filter { it.decision == Decision.SELL }
    val give = items.filter { it.decision == Decision.GIVE }
    val title = items.firstOrNull()?.session?.takeIf { it.isNotBlank() } ?: session

    fun shoot() {
        val file = viewModel.newCameraFile()
        cameraPath = file.path
        takePicture.launch(FileProvider.getUriForFile(context, viewModel.fileAuthority, file))
    }
    Scaffold(
        topBar = {
            TwoBitsTopAppBar(
                title = if (title.isBlank()) "Declutter" else "Declutter · $title",
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(horizontal = TwoBitsSpacing.screenH, vertical = TwoBitsSpacing.screenV), verticalArrangement = Arrangement.spacedBy(TwoBitsSpacing.screenV)) {
            if (items.isEmpty()) {
                item {
                    Text("Go through a closet or a room one thing at a time. For each, Given shows what it would sell for and what it's worth as a gift, and you pick keep, sell or give.")
                    OutlinedTextField(session, { session = it }, label = { Text("Where are you decluttering?") }, placeholder = { Text("Hall closet") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                }
            } else {
                item {
                    val done = items.size - items.count { it.decision == Decision.NONE }
                    Text("$done of ${items.size} decided", style = MaterialTheme.typography.labelLarge)
                }
            }
            if (reading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            message?.let { text ->
                item {
                    Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    if (needsAi) TextButton(onClick = onOpenAiSettings) { Text("Set up AI") }
                }
            }
            if (finishing) {
                item { Text("Finish the session", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
                if (give.isNotEmpty()) {
                    item {
                        Button(onClick = { viewModel.give(onOpenDropOff) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Add ${give.size} to a new drop-off · about ${Money.format(give.sumOf { it.giftValue })}")
                        }
                    }
                }
                handOffSection(keep, "Keep in Hoardr", HOARDR) { item -> sendTo(context, HOARDR, item, viewModel.fileAuthority) { viewModel.handedOff(item) } }
                handOffSection(sell, "Sell with Shelf Snap", SHELF_SNAP) { item -> sendTo(context, SHELF_SNAP, item, viewModel.fileAuthority) { viewModel.handedOff(item) } }
                if (items.none { it.decision != Decision.NONE }) item { Text("Nothing decided yet.") }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(TwoBitsSpacing.item)) {
                        TextButton(onClick = { finishing = false }) { Text("Back to the session") }
                        TextButton(onClick = {
                            viewModel.endSession {
                                finishing = false
                                session = ""
                            }
                        }) { Text(if (items.isEmpty()) "Done" else "End and clear the rest") }
                    }
                    if (items.isNotEmpty()) {
                        Text(
                            "Ending clears what's left here: things not decided, or kept and sold ones not sent yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                current?.let { thing ->
                    item { ThingCard(thing, checking = checking == thing.id, onCheckResale = { viewModel.checkResale(thing) }) }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(TwoBitsSpacing.item), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = { viewModel.decide(thing, Decision.KEEP) }, modifier = Modifier.weight(1f)) { Text("Keep") }
                            FilledTonalButton(onClick = { viewModel.decide(thing, Decision.SELL) }, modifier = Modifier.weight(1f)) { Text("Sell") }
                            Button(onClick = { viewModel.decide(thing, Decision.GIVE) }, modifier = Modifier.weight(1f)) { Text("Give") }
                        }
                        Text("Keep goes to Hoardr, Sell to Shelf Snap, and Give stays in Given.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(TwoBitsSpacing.item)) {
                        Button(onClick = ::shoot, enabled = !reading) { Text(if (items.isEmpty()) "Photograph the first thing" else "Next thing") }
                        TextButton(onClick = viewModel::undo) { Text("Undo") }
                        current?.let { TextButton(onClick = { viewModel.skip(it) }) { Text("Skip") } }
                    }
                }
                if (items.isNotEmpty()) {
                    item {
                        Text(
                            "Keep ${keep.size} · Sell ${sell.size} · ${Money.format(sell.sumOf { it.sellsFor })} · Give ${give.size} · ${Money.format(give.sumOf { it.giftValue })}",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            "Both prices come from the same read of the photo, so selling versus giving is a fair comparison. They're AI estimates to check, not quotes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    item { OutlinedButton(onClick = { finishing = true }, modifier = Modifier.fillMaxWidth()) { Text("Finish session") } }
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.handOffSection(
    things: List<DeclutterItem>,
    title: String,
    app: String,
    onSend: (DeclutterItem) -> Unit,
) {
    if (things.isEmpty()) return
    item(key = app) { Text("$title · ${things.size}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold) }
    items(things, key = { "$app-${it.id}" }) { thing ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TwoBitsSpacing.item)) {
            Text(thing.name, Modifier.weight(1f).padding(top = 12.dp))
            TextButton(onClick = { onSend(thing) }) { Text("Send") }
        }
        HorizontalDivider()
    }
}

@Composable
private fun ThingCard(
    thing: DeclutterItem,
    checking: Boolean,
    onCheckResale: () -> Unit,
) {
    Card {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(TwoBitsSpacing.half)) {
            if (thing.photo.isNotBlank()) {
                AsyncImage(
                    model = File(thing.photo),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(PHOTO_RATIO).clip(RoundedCornerShape(12.dp)),
                )
            }
            Text(thing.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text((ItemCondition.fromWireId(thing.condition) ?: ItemCondition.GOOD).label + " condition", style = MaterialTheme.typography.bodySmall)
            Text(if (thing.sellsFor > 0) "Sells for about ${Money.format(thing.sellsFor)}" else "Sells for: no estimate", style = MaterialTheme.typography.bodyLarge)
            Text(
                thing.sellsBasis.ifBlank { "An AI estimate from the photo." },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (checking) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else if (thing.sellsBasis.isBlank()) {
                TextButton(onClick = onCheckResale, contentPadding = PaddingValues(0.dp)) { Text("Check sold listings") }
            }
            Text("Gift value about ${Money.format(thing.giftValue)}", style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** Hands one thing's photo and name to Hoardr or Shelf Snap; the store page opens when it isn't installed. */
private fun sendTo(
    context: Context,
    app: String,
    thing: DeclutterItem,
    authority: String,
    onSent: () -> Unit,
) {
    val photo = thing.photo.takeIf { it.isNotBlank() && File(it).isFile } ?: return
    if (sendToApp(context, app, thing.name, listOf(FileProvider.getUriForFile(context, authority, File(photo))))) onSent()
}

private const val HOARDR = TwoBitsApps.HOARDR
private const val SHELF_SNAP = TwoBitsApps.SHELF_SNAP
private const val PHOTO_RATIO = 4f / 3f
