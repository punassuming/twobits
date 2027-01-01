package com.twobits.given.ui.dropoff

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.twobits.appkit.barcode.BarcodeCamera
import com.twobits.appkit.chat.ItemChatSession
import com.twobits.appkit.ui.FileStateSaver
import com.twobits.appkit.ui.ItemChatDialog
import com.twobits.appkit.ui.rememberTakePicture
import com.twobits.given.data.GivenItem
import com.twobits.given.domain.IrsRules
import com.twobits.given.domain.countedValue
import com.twobits.given.ui.common.dayLabel
import com.twobits.items.DonationCategory
import com.twobits.items.ItemCondition
import com.twobits.items.Money
import com.twobits.items.crop.PhotoStrip
import java.io.File
import java.time.Instant
import java.time.ZoneOffset

/** One drop-off: the charity, the date, its receipt, and its items bag by bag (canvas "Bag mode"). */
@Composable
fun DropOffScreen(
    dropOffId: Long,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: DropOffViewModel = hiltViewModel(),
) {
    LaunchedEffect(dropOffId) { viewModel.load(dropOffId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    var cameraFile by rememberSaveable(stateSaver = FileStateSaver) { mutableStateOf<File?>(null) }
    var receiptCamera by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<GivenItem?>(null) }
    var chatting by remember { mutableStateOf<Pair<ItemChatSession, String>?>(null) }
    var pickingDate by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { scanning = it }
    val takePicture =
        rememberTakePicture { saved ->
            val file = cameraFile
            if (saved && file != null) {
                if (receiptCamera) viewModel.receiptTaken(file) else viewModel.addPhoto(file)
            }
        }
    val pickPhotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PICK)) { viewModel.addPickedPhotos(it) }
    val pickReceipt = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(viewModel::receiptPicked) }

    fun shoot(receipt: Boolean) {
        val file = viewModel.newCameraFile()
        cameraFile = file
        receiptCamera = receipt
        takePicture.launch(FileProvider.getUriForFile(context, viewModel.fileAuthority, file))
    }

    val entry = state.entry
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(entry?.dropOff?.charity?.ifBlank { null } ?: "Drop-off") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = { IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, contentDescription = "Delete drop-off") } },
            )
        },
    ) { padding ->
        if (entry == null) return@Scaffold
        val items = entry.items
        val total = items.sumOf(::countedValue)
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { CharityField(entry.dropOff.charity, state.charities, viewModel::setCharity) }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Date", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { pickingDate = true }) { Text(dayLabel(entry.dropOff.epochDay)) }
                }
            }
            item {
                ReceiptRow(
                    hasReceipt = entry.dropOff.receiptPhoto.isNotBlank(),
                    receiptPhoto = entry.dropOff.receiptPhoto,
                    onShoot = { shoot(receipt = true) },
                    onPick = { pickReceipt.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                )
            }
            if (total >= IrsRules.ACKNOWLEDGMENT_AT) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Written acknowledgment kept", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "A gift of ${Money.format(IrsRules.ACKNOWLEDGMENT_AT)} or more needs the charity's written acknowledgment.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = entry.dropOff.hasAcknowledgment, onCheckedChange = viewModel::setAcknowledgment)
                    }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Bag ${state.bag}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (state.bagMode) "Hold up one item per photo" else "A photo can show many items",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(checked = state.bagMode, onCheckedChange = viewModel::setBagMode)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { shoot(receipt = false) }, enabled = !state.reading) {
                                Icon(Icons.Default.CameraAlt, contentDescription = null)
                                Text("  Photo")
                            }
                            OutlinedButton(
                                onClick = { pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                enabled = !state.reading,
                            ) {
                                Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                                Text("  Choose")
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                                if (granted) scanning = true else askCamera.launch(Manifest.permission.CAMERA)
                            }, enabled = !state.reading) {
                                Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                                Text("  Scan barcodes")
                            }
                            TextButton(onClick = viewModel::nextBag) { Text("Seal bag ${state.bag}") }
                        }
                        if (state.photos.isNotEmpty()) {
                            PhotoStrip(
                                paths = state.photos.map { it.path },
                                onCropped = viewModel::replacePhoto,
                                onRemove = viewModel::removePhoto,
                                onCropFailed = { Toast.makeText(context, "Couldn't crop that photo. Try again.", Toast.LENGTH_SHORT).show() },
                            )
                            Button(onClick = viewModel::readPhotos, enabled = !state.reading, modifier = Modifier.fillMaxWidth()) {
                                Text(if (state.photos.size == 1) "Read this photo" else "Read ${state.photos.size} photos")
                            }
                        }
                        if (state.reading) LinearProgressIndicator(Modifier.fillMaxWidth())
                        state.message?.let { message ->
                            Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            if (state.needsKey) TextButton(onClick = onOpenSettings) { Text("Set up AI") }
                        }
                    }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${items.sumOf { it.quantity }} items", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Text("About ${Money.format(total)}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                }
            }
            // Bag by bag, newest first, each with its count and what it counts for.
            items.groupBy { it.bag }.toSortedMap(compareByDescending { it }).forEach { (bag, inBag) ->
                item(key = "bag-$bag") {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            (if (bag > 0) "Bag $bag" else "Not in a bag") + " · ${inBag.sumOf { it.quantity }} items",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.weight(1f),
                        )
                        Text("About ${Money.format(inBag.sumOf(::countedValue))}", style = MaterialTheme.typography.labelLarge)
                    }
                }
                items(inBag.sortedByDescending { it.id }, key = { it.id }) { item ->
                    ItemRow(item, onClick = { editing = item }, onCondition = { viewModel.updateItem(item.copy(condition = it.wireId)) })
                }
            }
            item { AddByHand(viewModel::addByHand) }
            item {
                Text(
                    "Worn clothing and household items count as $0: the IRS allows them only in good used condition or better. Values are thrift-store prices, never new prices.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item { Spacer(Modifier.height(48.dp)) }
        }
    }
    editing?.let { item ->
        ItemEditor(item, onSave = {
            viewModel.updateItem(it)
            editing = null
        }, onDelete = {
            viewModel.deleteItem(item)
            editing = null
        }, onDismiss = { editing = null }, onChat = {
            editing = null
            chatting = viewModel.chatFor(item.id) to item.name
        })
    }
    chatting?.let { (session, name) ->
        val chatState by session.state.collectAsStateWithLifecycle()
        ItemChatDialog(
            itemName = name,
            state = chatState,
            onSend = session::send,
            onUndo = session::undo,
            onClear = session::clear,
            onOpenSettings = {
                chatting = null
                onOpenSettings()
            },
            onDismiss = { chatting = null },
        )
    }
    state.receipt?.let { pending -> ReceiptDialog(pending, onAttach = viewModel::attachReceipt, onDiscard = viewModel::discardReceipt) }
    if (pickingDate && entry != null) {
        val picker = rememberDatePickerState(initialSelectedDateMillis = entry.dropOff.epochDay * DAY_MS)
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton(onClick = {
                    picker.selectedDateMillis?.let {
                        viewModel.setDay(
                            Instant
                                .ofEpochMilli(it)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                                .toEpochDay(),
                        )
                    }
                    pickingDate = false
                }) { Text("Set") }
            },
            dismissButton = { TextButton(onClick = { pickingDate = false }) { Text("Cancel") } },
        ) { DatePicker(state = picker) }
    }
    if (scanning) {
        ScanDialog(
            scanned = state.scanned,
            bag = state.bag,
            onCode = viewModel::scanned,
            onAdd = {
                viewModel.addScanned()
                scanning = false
            },
            onClose = {
                viewModel.clearScanned()
                scanning = false
            },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this drop-off?") },
            text = { Text("Its items, photos and receipt are removed from Given.") },
            confirmButton = { TextButton(onClick = { viewModel.delete(onBack) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Keep") } },
        )
    }
}

private const val MAX_PICK = 12
private const val DAY_MS = 86_400_000L

@Composable
private fun CharityField(
    charity: String,
    suggestions: List<String>,
    onChange: (String) -> Unit,
) {
    var text by remember { mutableStateOf(charity) }
    LaunchedEffect(charity) { if (text.isBlank() && charity.isNotBlank()) text = charity }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = {
                text = it
                onChange(it)
            },
            label = { Text("Charity") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        val matches = suggestions.filter { it != text && (text.isBlank() || it.contains(text, ignoreCase = true)) }.take(3)
        matches.forEach { name ->
            Text(
                name,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier =
                    Modifier
                        .clickable {
                            text = name
                            onChange(name)
                        }.padding(vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun ReceiptRow(
    hasReceipt: Boolean,
    receiptPhoto: String,
    onShoot: () -> Unit,
    onPick: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (hasReceipt) {
            AsyncImage(
                model = File(receiptPhoto),
                contentDescription = "Charity receipt",
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)),
            )
        } else {
            Icon(Icons.Default.Receipt, contentDescription = null)
        }
        Column(Modifier.weight(1f)) {
            Text(if (hasReceipt) "Receipt saved" else "No charity receipt yet", style = MaterialTheme.typography.bodyMedium)
            Text("Every gift needs the charity's receipt.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = onShoot) { Text(if (hasReceipt) "Replace" else "Scan") }
        if (!hasReceipt) TextButton(onClick = onPick) { Text("Choose") }
    }
}

@Composable
private fun ItemRow(
    item: GivenItem,
    onClick: () -> Unit,
    onCondition: (ItemCondition) -> Unit,
) {
    var choosing by remember { mutableStateOf(false) }
    val condition = ItemCondition.fromWireId(item.condition) ?: ItemCondition.GOOD
    val counted = countedValue(item)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (item.photo.isNotBlank()) {
            AsyncImage(
                model = File(item.photo),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(if (item.quantity > 1) "${item.name} × ${item.quantity}" else item.name, style = MaterialTheme.typography.bodyMedium)
            Text(
                listOf(DonationCategory.fromWireId(item.category).label, item.valueBasis)
                    .filter { it.isNotBlank() }
                    .joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box {
            // Tap the condition to change it: worn clothing counts as $0, so this is the one most often fixed.
            TextButton(onClick = { choosing = true }) { Text(condition.label) }
            DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                ItemCondition.entries.forEach { option ->
                    DropdownMenuItem(text = { Text(option.label) }, onClick = {
                        choosing = false
                        onCondition(option)
                    })
                }
            }
        }
        Text(Money.format(counted), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun AddByHand(onAdd: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Add an item by hand") }, singleLine = true, modifier = Modifier.weight(1f))
        TextButton(onClick = {
            onAdd(name)
            name = ""
        }, enabled = name.isNotBlank()) { Text("Add") }
    }
}

/** Scan book, music and film barcodes one after another, then add what was found to the bag. */
@Composable
private fun ScanDialog(
    scanned: List<ScannedCode>,
    bag: Int,
    onCode: (String) -> Unit,
    onAdd: () -> Unit,
    onClose: () -> Unit,
) {
    val found = scanned.count { it.item != null }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Scan barcodes into bag $bag") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BarcodeCamera(onCode = onCode, onError = { onClose() }, modifier = Modifier.fillMaxWidth().height(220.dp))
                if (scanned.isEmpty()) Text("Hold up one barcode at a time: books, CDs, DVDs and games.", style = MaterialTheme.typography.bodySmall)
                scanned.takeLast(SCAN_ROWS).reversed().forEach { code ->
                    Text(
                        when {
                            code.lookingUp -> "Looking up ${code.code}…"
                            code.item != null ->
                                code.item.title.ifBlank { code.code } + (
                                    code.item.by
                                        .takeIf { it.isNotBlank() }
                                        ?.let { ", $it" } ?: ""
                                )
                            else -> "${code.code}: not found; add it by hand or with a photo"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onAdd, enabled = found > 0 && scanned.none { it.lookingUp }) { Text(if (found > 0) "Add $found" else "Add") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

private const val SCAN_ROWS = 6
