package com.twobits.given.ui.receipt

import android.net.Uri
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.twobits.appkit.ai.NoAiSourceException
import com.twobits.appkit.ui.FileStateSaver
import com.twobits.appkit.ui.rememberTakePicture
import com.twobits.given.data.DropOffWithItems
import com.twobits.given.data.GivenRepository
import com.twobits.given.data.ReceiptFacts
import com.twobits.given.domain.countedValue
import com.twobits.given.domain.matchReceipt
import com.twobits.given.ui.common.dayLabel
import com.twobits.items.Money
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class ReceiptMatchState(
    val photo: File? = null,
    val facts: ReceiptFacts? = null,
    val reading: Boolean = false,
    /** Drop-offs the receipt could belong to, best first. */
    val matches: List<DropOffWithItems> = emptyList(),
    /** Every recent drop-off, for "Pick another". */
    val all: List<DropOffWithItems> = emptyList(),
    val chosenId: Long? = null,
    val message: String? = null,
) {
    val chosen: DropOffWithItems? get() = all.firstOrNull { it.dropOff.id == chosenId }
}

@HiltViewModel
class ReceiptMatchViewModel
    @Inject
    constructor(
        private val repository: GivenRepository,
    ) : ViewModel() {
        val state = MutableStateFlow(ReceiptMatchState())
        val fileAuthority: String get() = repository.fileAuthority

        fun newCameraFile(): File = repository.newCameraFile()

        fun picked(uri: Uri) {
            repository.importPhoto(uri)?.let(::taken) ?: state.update { it.copy(message = "That photo couldn't be read.") }
        }

        fun taken(file: File) {
            state.update { it.copy(photo = file, reading = true, message = null) }
            viewModelScope.launch {
                val all = repository.recentDropOffs()
                val facts =
                    try {
                        repository.readReceipt(file)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: NoAiSourceException) {
                        state.update { it.copy(message = "Set up AI to read the receipt, or pick the drop-off it belongs to below.") }
                        null
                    } catch (
                        @Suppress("TooGenericExceptionCaught") e: Exception,
                    ) {
                        state.update { it.copy(message = "The receipt couldn't be read (${e.message}). Pick the drop-off it belongs to below.") }
                        null
                    }
                val matches = facts?.let { matchReceipt(it, all) }.orEmpty()
                state.update { it.copy(reading = false, facts = facts, all = all, matches = matches, chosenId = matches.firstOrNull()?.dropOff?.id) }
            }
        }

        fun choose(id: Long) = state.update { it.copy(chosenId = id) }

        fun attach(onDone: (Long) -> Unit) {
            val current = state.value
            val photo = current.photo ?: return
            val id = current.chosenId ?: return
            viewModelScope.launch {
                repository.attachReceipt(id, photo, current.facts)
                state.value = ReceiptMatchState()
                onDone(id)
            }
        }

        override fun onCleared() {
            // A photo never attached isn't kept.
            state.value.photo?.let(repository::deletePhoto)
        }
    }

/** Scan a receipt and find the drop-off it belongs to (canvas "Match a receipt"). */
@Composable
fun ReceiptMatchScreen(
    onBack: () -> Unit,
    onAttached: (Long) -> Unit,
    viewModel: ReceiptMatchViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var cameraFile by rememberSaveable(stateSaver = FileStateSaver) { mutableStateOf<File?>(null) }
    var picking by remember { mutableStateOf(false) }
    val takePicture = rememberTakePicture { saved -> cameraFile?.takeIf { saved }?.let(viewModel::taken) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(viewModel::picked) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Match a receipt") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (state.photo == null) {
                item {
                    Text("Scan the charity's receipt and Given finds the drop-off it belongs to.", style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                        Button(onClick = {
                            val file = viewModel.newCameraFile()
                            cameraFile = file
                            takePicture.launch(FileProvider.getUriForFile(context, viewModel.fileAuthority, file))
                        }) { Text("Scan receipt") }
                        OutlinedButton(onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text("Choose") }
                    }
                }
            }
            if (state.reading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            state.message?.let { item { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) } }
            state.facts?.let { facts ->
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Receipt scanned", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text("Charity: ${facts.charity.ifBlank { "not on the receipt" }} (read from receipt)")
                        Text("Date: ${facts.date?.let { dayLabel(it.toEpochDay()) } ?: "not on the receipt"}")
                        if (facts.says.isNotBlank()) Text("Says: \"${facts.says}\"")
                    }
                }
            }
            if (!state.reading && state.photo != null) {
                val chosen = state.chosen
                item {
                    if (chosen != null) {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    if (chosen.dropOff.id ==
                                        state.matches
                                            .firstOrNull()
                                            ?.dropOff
                                            ?.id
                                    ) {
                                        "Matches this drop-off"
                                    } else {
                                        "Attach to this drop-off"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                DropOffSummary(chosen)
                                if (chosen.dropOff.receiptPhoto.isNotBlank()) Text("It already has a receipt; this one replaces it.", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    } else {
                        Text(if (state.all.isEmpty()) "No drop-offs yet. Add the drop-off first, then attach its receipt there." else "No drop-off matches. Pick the one it belongs to.")
                    }
                }
                item {
                    Text(
                        "The receipt lists no values, which is normal. Given keeps your item list and photos with it as the record of what you gave.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.all.isNotEmpty()) OutlinedButton(onClick = { picking = !picking }) { Text("Pick another") }
                        Button(onClick = { viewModel.attach(onAttached) }, enabled = chosen != null) { Text("Attach receipt") }
                    }
                }
                if (picking) {
                    items(state.all, key = { it.dropOff.id }) { entry ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.choose(entry.dropOff.id)
                                    picking = false
                                }.padding(vertical = 6.dp),
                        ) { DropOffSummary(entry) }
                    }
                }
            }
        }
    }
}

@Composable
private fun DropOffSummary(entry: DropOffWithItems) {
    val bags =
        entry.items
            .map { it.bag }
            .filter { it > 0 }
            .distinct()
            .size
    Text("${entry.dropOff.charity.ifBlank { "No charity yet" }} · ${dayLabel(entry.dropOff.epochDay)}", fontWeight = FontWeight.SemiBold)
    Text(
        listOfNotNull(
            bags.takeIf { it > 0 }?.let { "$it bags and boxes" },
            "${entry.items.sumOf { it.quantity }} items",
            "about ${Money.format(entry.items.sumOf(::countedValue))}",
        ).joinToString(" · "),
        style = MaterialTheme.typography.bodySmall,
    )
}
