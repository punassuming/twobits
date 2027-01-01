package com.twobits.hoardr.ui.scan

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.twobits.appkit.barcode.BarcodeCamera
import com.twobits.appkit.barcode.BarcodeItem
import com.twobits.appkit.barcode.BarcodeLookup
import com.twobits.hoardr.data.HoardrRepository
import com.twobits.hoardr.domain.barcodeOf
import com.twobits.hoardr.domain.fields
import com.twobits.items.ItemType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** One scanned barcode and what it turned out to be. */
data class ScanRow(
    val code: String,
    val looking: Boolean = true,
    val found: BarcodeItem? = null,
    /** How many of this item the collection already holds. */
    val alreadyHave: Int = 0,
)

data class ScanState(
    val type: ItemType? = null,
    val rows: List<ScanRow> = emptyList(),
    val added: Int? = null,
    val error: String? = null,
    /** Items just added whose values haven't been looked up; the person chooses to spend lookups on them. */
    val unvalued: List<Long> = emptyList(),
    /** Lookups done and to do while values are being looked up. */
    val valuing: Pair<Int, Int>? = null,
) {
    val ready: List<ScanRow> get() = rows.filter { it.found != null }
}

@HiltViewModel
class ScanViewModel
    @Inject
    constructor(
        private val repository: HoardrRepository,
        private val lookup: BarcodeLookup,
    ) : ViewModel() {
        val state = MutableStateFlow(ScanState())

        fun start(typeId: String) =
            viewModelScope.launch {
                state.update { it.copy(type = repository.types().firstOrNull { t -> t.id == typeId }) }
            }

        /** A code the camera saw: looked up once, however many frames show it. */
        fun onCode(code: String) {
            val digits = code.filter { it.isDigit() }
            if (digits.length < MIN_DIGITS || state.value.rows.any { it.code == digits }) return
            state.update { it.copy(rows = listOf(ScanRow(digits)) + it.rows, added = null) }
            viewModelScope.launch {
                val type = state.value.type
                val found = runCatching { lookup.lookUp(digits, music = type?.id == "music") }.getOrNull()
                val have = repository.observeItems().first().count { it.typeId == type?.id && barcodeOf(it.fields(), type) == digits }
                state.update { s -> s.copy(rows = s.rows.map { if (it.code == digits) it.copy(looking = false, found = found, alreadyHave = have) else it }) }
            }
        }

        fun remove(code: String) = state.update { s -> s.copy(rows = s.rows.filterNot { it.code == code }) }

        fun addAll() =
            viewModelScope.launch {
                val type = state.value.type ?: return@launch
                val found = state.value.ready.mapNotNull { it.found }
                val ids = repository.addScanned(type, found)
                state.update { it.copy(rows = it.rows.filter { row -> row.found == null }, added = ids.size, unvalued = it.unvalued + ids) }
            }

        /**
         * Looks up values for the items just added, a batch at a time, while this screen is open.
         * Each lookup is one of the month's Pro lookups (or a call on the person's key), so it only
         * runs when they ask, and stops if they leave.
         */
        fun lookUpValues() =
            viewModelScope.launch {
                val batch = state.value.unvalued.take(HoardrRepository.MAX_BATCH_LOOKUPS)
                if (batch.isEmpty()) return@launch
                state.update { it.copy(valuing = 0 to batch.size) }
                try {
                    var failed = 0
                    batch.forEachIndexed { i, id ->
                        val ok = runCatching { repository.refreshValue(id) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.isSuccess
                        if (!ok) failed++
                        // A failed lookup stays in the list, so the button can try it again.
                        state.update { s -> s.copy(valuing = (i + 1) to batch.size, unvalued = if (ok) s.unvalued - id else s.unvalued) }
                    }
                    if (failed > 0) state.update { it.copy(error = "$failed value lookups didn't finish. Tap Look up values to try them again.") }
                } finally {
                    state.update { it.copy(valuing = null) }
                }
            }

        fun cameraError(message: String) = state.update { it.copy(error = message) }

        private companion object {
            const val MIN_DIGITS = 8
        }
    }

/** Batch barcode scan (canvas "Scan into Music"): keeps scanning as each case is held up. */
@Composable
fun ScanScreen(
    typeId: String,
    onBack: () -> Unit,
    onPhotoInstead: () -> Unit,
    viewModel: ScanViewModel = hiltViewModel(),
) {
    LaunchedEffect(typeId) { viewModel.start(typeId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) askCamera.launch(Manifest.permission.CAMERA) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Scan into ${state.type?.name.orEmpty()}") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Box(Modifier.fillMaxWidth().height(260.dp)) {
                if (granted) {
                    BarcodeCamera(onCode = viewModel::onCode, onError = viewModel::cameraError, modifier = Modifier.fillMaxSize())
                } else {
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Hoardr needs the camera to scan barcodes.")
                        TextButton(onClick = { askCamera.launch(Manifest.permission.CAMERA) }) { Text("Allow camera") }
                    }
                }
            }
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Keeps scanning. Turn each case and hold its barcode here.", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "${state.rows.size} scanned · values are looked up from listings after you add them",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.added?.let { Text("Added $it.", color = MaterialTheme.colorScheme.primary) }
                val valuing = state.valuing
                if (valuing != null) {
                    Text("Looking up values: ${valuing.first} of ${valuing.second}. Stay on this screen to finish.", style = MaterialTheme.typography.bodySmall)
                } else if (state.unvalued.isNotEmpty()) {
                    val next = minOf(state.unvalued.size, HoardrRepository.MAX_BATCH_LOOKUPS)
                    TextButton(onClick = viewModel::lookUpValues) { Text("Look up values for $next (uses $next lookups)") }
                }
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(state.rows, key = { it.code }) { row ->
                    ScanRowView(row, onPhotoInstead = onPhotoInstead, onRemove = { viewModel.remove(row.code) })
                }
            }
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onPhotoInstead) { Text("Shelf photo") }
                Button(onClick = viewModel::addAll, enabled = state.ready.isNotEmpty(), modifier = Modifier.weight(1f)) {
                    Text(if (state.ready.isEmpty()) "Add" else "Add all ${state.ready.size}")
                }
            }
        }
    }
}

@Composable
private fun ScanRowView(
    row: ScanRow,
    onPhotoInstead: () -> Unit,
    onRemove: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        when {
            row.looking ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(Modifier.height(16.dp))
                    Text("Looking up ${row.code}…", style = MaterialTheme.typography.bodyMedium)
                }
            row.found == null -> {
                Text("No match for ${row.code}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Row {
                    TextButton(onClick = onPhotoInstead) { Text("Take a photo of the cover instead") }
                    TextButton(onClick = onRemove) { Text("Remove") }
                }
            }
            else -> {
                val found = row.found
                Text(found.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    listOf(found.by, found.format, found.year).filter { it.isNotBlank() }.joinToString(" · ") +
                        (if (row.alreadyHave > 0) " · already in your collection, this is copy ${row.alreadyHave + 1}" else ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text("From ${found.source}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        HorizontalDivider(Modifier.padding(top = 6.dp))
    }
}
