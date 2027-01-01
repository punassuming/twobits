package com.twobits.hoardr.ui.snap

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.twobits.appkit.ui.FileStateSaver
import com.twobits.appkit.ui.rememberTakePicture
import com.twobits.items.CaptureMode
import com.twobits.items.Money
import java.io.File

/** Adds items from photos: one item from several sides, or a shelf of many (canvas "Snap items"). */
@Composable
fun SnapScreen(
    typeId: String?,
    boxId: Long?,
    onDone: () -> Unit,
    onOpenSettings: () -> Unit,
    onScan: (String) -> Unit,
    viewModel: SnapViewModel = hiltViewModel(),
) {
    LaunchedEffect(typeId, boxId) { viewModel.start(typeId, boxId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var cameraFile by rememberSaveable(stateSaver = FileStateSaver) { mutableStateOf<File?>(null) }
    val takePicture =
        rememberTakePicture { saved ->
            cameraFile?.takeIf { saved }?.let(viewModel::addPhoto)
        }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PICK)) { viewModel.addPicked(it) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (boxId != null) "Add what's in the box" else "Snap items") },
                navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text("File under", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = state.typeId == null, onClick = { viewModel.setType(null) }, label = { Text("Let the AI sort") })
                    state.types.forEach { type -> FilterChip(selected = state.typeId == type.id, onClick = { viewModel.setType(type.id) }, label = { Text(type.name) }) }
                }
            }
            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(selected = !state.shelf, onClick = { viewModel.setShelf(false) }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("One item") }
                    SegmentedButton(selected = state.shelf, onClick = { viewModel.setShelf(true) }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Shelf of many") }
                }
                Text(
                    if (state.shelf) "Photograph a shelf or a pile: each item in it becomes its own entry." else "Take a photo from each side; they all show one item.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        val file = viewModel.newCameraFile()
                        cameraFile = file
                        takePicture.launch(FileProvider.getUriForFile(context, viewModel.fileAuthority, file))
                    }) {
                        Icon(Icons.Default.CameraAlt, contentDescription = null)
                        Text("  Photo")
                    }
                    OutlinedButton(onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                        Text("  Choose")
                    }
                    if (state.photos.isNotEmpty()) TextButton(onClick = viewModel::clearPhotos) { Text("Clear") }
                }
            }
            val scanType = state.types.firstOrNull { it.id == state.typeId }?.takeIf { CaptureMode.BARCODE in it.capture }
            if (scanType != null) {
                item {
                    OutlinedButton(onClick = { onScan(scanType.id) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Scan barcodes into ${scanType.name}")
                    }
                }
            }
            if (state.photos.isNotEmpty()) {
                item {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.photos.forEach { file ->
                            AsyncImage(model = file, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(72.dp).clip(RoundedCornerShape(10.dp)))
                        }
                    }
                }
                if (state.batch == null) {
                    item {
                        Button(onClick = viewModel::read, enabled = !state.reading, modifier = Modifier.fillMaxWidth()) {
                            Text(if (state.photos.size == 1) "Read this photo" else "Read ${state.photos.size} photos")
                        }
                    }
                }
            }
            if (state.reading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            state.message?.let { message ->
                item {
                    Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    if (state.needsKey) TextButton(onClick = onOpenSettings) { Text("Set up AI") }
                }
            }
            state.batch?.let { batch ->
                if (batch.items.isNotEmpty()) {
                    item { Text("Found ${batch.items.size}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold) }
                    itemsIndexed(batch.items) { i, read ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = i in state.kept, onCheckedChange = { viewModel.toggle(i) })
                            Column(Modifier.weight(1f)) {
                                Text(if (read.quantity > 1) "${read.name} × ${read.quantity}" else read.name, style = MaterialTheme.typography.bodyMedium)
                                val type = state.types.firstOrNull { it.id == read.kind }?.name ?: "Type not set"
                                val detail = (listOf(type) + read.fields.values.take(2)).joinToString(" · ")
                                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            read.estimate?.let { Text(Money.format(it), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium) }
                        }
                    }
                    item {
                        Button(onClick = { viewModel.save(onDone) }, enabled = state.kept.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                            Text(if (state.kept.size == 1) "Add 1 item" else "Add all ${state.kept.size}")
                        }
                        Text(
                            "Values are estimates from sold prices for the same item, labelled with where they came from. You can refresh one any time.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

private const val MAX_PICK = 12
