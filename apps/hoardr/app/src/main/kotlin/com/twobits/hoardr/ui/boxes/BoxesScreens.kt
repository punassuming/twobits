package com.twobits.hoardr.ui.boxes

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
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
import com.twobits.appkit.barcode.BarcodeCamera
import com.twobits.hoardr.data.HoardItem
import com.twobits.hoardr.data.HoardrRepository
import com.twobits.hoardr.domain.Code39
import com.twobits.hoardr.domain.boxCode
import com.twobits.hoardr.domain.boxNumberFrom
import com.twobits.hoardr.domain.fields
import com.twobits.hoardr.domain.writeBoxLabels
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

private fun HoardItem.boxNumber(): Int = fields()["box_number"]?.toIntOrNull() ?: 0

private fun HoardItem.isUnpacked(): Boolean = fields()["unpacked"].orEmpty().let { it.equals("yes", true) || it.equals("true", true) }

/** Writes box labels to a PDF in the app's cache and opens the share sheet to print or save it. */
private suspend fun shareLabels(
    context: Context,
    authority: String,
    boxes: List<HoardItem>,
) {
    val file = withContext(Dispatchers.IO) { File(context.cacheDir, "hoardr-box-labels.pdf").also { out -> out.outputStream().use { writeBoxLabels(boxes, it) } } }
    val uri = FileProvider.getUriForFile(context, authority, file)
    val send = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, "Print or save labels"))
}

@HiltViewModel
class BoxesViewModel
    @Inject
    constructor(
        private val repository: HoardrRepository,
    ) : ViewModel() {
        val boxes: StateFlow<List<HoardItem>> = repository.observeBoxes().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), emptyList())
        val answers = MutableStateFlow<List<Pair<HoardItem, HoardItem>>?>(null)
        val message = MutableStateFlow<String?>(null)
        val authority: String get() = repository.fileAuthority

        fun ask(query: String) = viewModelScope.launch { answers.value = repository.findInBoxes(query) }

        fun addBox(
            room: String,
            onAdded: (Long) -> Unit,
        ) = viewModelScope.launch { onAdded(repository.addBox(room.trim())) }

        /** A scanned label: opens its box, or says it isn't a Hoardr label or the box is gone. */
        fun scanned(
            code: String,
            onOpen: (Long) -> Unit,
        ) = viewModelScope.launch {
            val number = boxNumberFrom(code)
            val box = number?.let { repository.boxByNumber(it) }
            when {
                number == null -> message.value = "That isn't a Hoardr box label."
                box == null -> message.value = "There's no box $number any more."
                else -> onOpen(box.id)
            }
        }

        private companion object {
            const val STOP_MS = 5_000L
        }
    }

/** Moving boxes: every box, "which box has…", scan a label to open its box, and print labels. */
@Composable
fun BoxesScreen(
    onBack: () -> Unit,
    onOpenBox: (Long) -> Unit,
    viewModel: BoxesViewModel = hiltViewModel(),
) {
    val boxes by viewModel.boxes.collectAsStateWithLifecycle()
    val answers by viewModel.answers.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var printing by remember { mutableStateOf(false) }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { scanning = it }
    LaunchedEffect(printing) {
        if (printing) {
            shareLabels(context, viewModel.authority, boxes)
            printing = false
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Boxes") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = {
                    IconButton(onClick = {
                        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                        if (granted) scanning = true else askCamera.launch(Manifest.permission.CAMERA)
                    }) { Icon(Icons.Default.QrCodeScanner, contentDescription = "Scan a box label") }
                    IconButton(onClick = { printing = true }, enabled = boxes.isNotEmpty()) { Icon(Icons.Default.Print, contentDescription = "Print labels") }
                },
            )
        },
        floatingActionButton = { ExtendedFloatingActionButton(onClick = { adding = true }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("New box") }) },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(query, { query = it }, Modifier.weight(1f), placeholder = { Text("Which box has the kettle?") }, singleLine = true)
                    Button(onClick = { viewModel.ask(query) }, enabled = query.isNotBlank()) { Text("Find") }
                }
            }
            answers?.let { found ->
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (found.isEmpty()) Text("Nothing packed matches \"$query\".")
                            found.forEach { (item, box) ->
                                val where = "Box ${box.boxNumber()}" + (box.fields()["room"]?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
                                Text(
                                    if (item.id == box.id) "$where lists it in its contents" else "${item.name} is in $where",
                                    Modifier.clickable { onOpenBox(box.id) },
                                )
                            }
                        }
                    }
                }
            }
            message?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
            if (boxes.isEmpty()) {
                item {
                    Text(
                        "Add a box for each one you pack. Print its label, or write its number on it, and scan the label later to see what's inside.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(boxes, key = { it.id }) { box ->
                Card(Modifier.fillMaxWidth().clickable { onOpenBox(box.id) }) {
                    Column(Modifier.padding(14.dp)) {
                        Text("Box ${box.boxNumber()}" + (box.fields()["room"]?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""), fontWeight = FontWeight.SemiBold)
                        Text(if (box.isUnpacked()) "Unpacked" else "Packed", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
    if (adding) {
        var room by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text("New box") },
            text = { OutlinedTextField(room, { room = it }, label = { Text("Goes to which room?") }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    adding = false
                    viewModel.addBox(room, onOpenBox)
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } },
        )
    }
    if (scanning) {
        AlertDialog(
            onDismissRequest = { scanning = false },
            title = { Text("Scan a box label") },
            text = {
                var handled by remember { mutableStateOf(false) }
                BarcodeCamera(
                    onCode = { code ->
                        // Frames keep arriving until the dialog closes: open the box once.
                        if (!handled && boxNumberFrom(code) != null) {
                            handled = true
                            scanning = false
                            viewModel.scanned(code, onOpenBox)
                        }
                    },
                    onError = { scanning = false },
                    modifier = Modifier.fillMaxWidth().height(260.dp),
                )
            },
            confirmButton = { TextButton(onClick = { scanning = false }) { Text("Close") } },
        )
    }
}

data class BoxState(
    val box: HoardItem? = null,
    val inside: List<HoardItem> = emptyList(),
)

@HiltViewModel
class BoxViewModel
    @Inject
    constructor(
        handle: SavedStateHandle,
        private val repository: HoardrRepository,
    ) : ViewModel() {
        private val boxId: Long = handle["id"] ?: 0L

        val state: StateFlow<BoxState> =
            combine(repository.observeItem(boxId), repository.observeInBox(boxId)) { box, inside -> BoxState(box, inside) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BoxState())
        val authority: String get() = repository.fileAuthority

        fun setUnpacked(unpacked: Boolean) = viewModelScope.launch { state.value.box?.let { repository.setUnpacked(it, unpacked) } }

        fun takeOut(item: HoardItem) = viewModelScope.launch { repository.putInBox(item, null) }
    }

/** One box (canvas "Box 14 · Kitchen"): its label, what's inside, add a photo, mark unpacked. */
@Composable
fun BoxScreen(
    onBack: () -> Unit,
    onAddPhoto: (Long) -> Unit,
    onOpenItem: (Long) -> Unit,
    viewModel: BoxViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var printing by remember { mutableStateOf(false) }
    val box = state.box
    LaunchedEffect(printing) {
        if (printing && box != null) {
            shareLabels(context, viewModel.authority, listOf(box))
            printing = false
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(box?.let { "Box ${it.boxNumber()}" + (it.fields()["room"]?.takeIf { r -> r.isNotBlank() }?.let { r -> " · $r" } ?: "") }.orEmpty()) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = { IconButton(onClick = { printing = true }) { Icon(Icons.Default.Print, contentDescription = "Print this label") } },
            )
        },
    ) { padding ->
        if (box == null) return@Scaffold
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LabelBars(boxCode(box.boxNumber()), Modifier.fillMaxWidth().height(64.dp))
                        Text(boxCode(box.boxNumber()), color = Color.Black, style = MaterialTheme.typography.labelMedium)
                        Text("Scan to open this box. Print labels for every box, or write the number on the box by hand.", color = Color.DarkGray, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            box.fields()["contents"]?.takeIf { it.isNotBlank() }?.let { item { Text("Contents: $it") } }
            item { Text("Inside · ${state.inside.sumOf { it.quantity.coerceAtLeast(1) }} things", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold) }
            items(state.inside, key = { it.id }) { thing ->
                Row(Modifier.fillMaxWidth().clickable { onOpenItem(thing.id) }.padding(vertical = 6.dp)) {
                    Text(thing.name + if (thing.quantity > 1) " × ${thing.quantity}" else "", Modifier.weight(1f))
                    TextButton(onClick = { viewModel.takeOut(thing) }) { Text("Take out") }
                }
                HorizontalDivider()
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onAddPhoto(box.id) }) { Text("Add a photo") }
                    OutlinedButton(onClick = { viewModel.setUnpacked(!box.isUnpacked()) }) { Text(if (box.isUnpacked()) "Mark packed" else "Mark unpacked") }
                }
            }
        }
    }
}

/** The box label's Code 39 bars, drawn to fit. */
@Composable
private fun LabelBars(
    code: String,
    modifier: Modifier,
) {
    val widths = remember(code) { Code39.widths(code) }
    Canvas(modifier) {
        val unit = size.width / widths.sum()
        var x = 0f
        widths.forEachIndexed { i, w ->
            if (i % 2 == 0) drawRect(Color.Black, Offset(x, 0f), Size(w * unit, size.height))
            x += w * unit
        }
    }
}
