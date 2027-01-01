package com.twobits.hoardr.ui.rooms

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.twobits.hoardr.data.HoardrRepository
import com.twobits.hoardr.domain.RoomGroup
import com.twobits.hoardr.domain.rooms
import com.twobits.hoardr.domain.writeRoomsPdf
import com.twobits.items.ItemType
import com.twobits.items.Money
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

data class RoomsState(
    val type: ItemType? = null,
    val groups: List<RoomGroup> = emptyList(),
)

@HiltViewModel
class RoomsViewModel
    @Inject
    constructor(
        handle: SavedStateHandle,
        private val repository: HoardrRepository,
    ) : ViewModel() {
        private val typeId: String = handle["type"] ?: "furniture"
        val state: StateFlow<RoomsState> =
            combine(repository.observeTypes(), repository.observeItems()) { types, items ->
                val type = types.firstOrNull { it.id == typeId }
                RoomsState(type, type?.let { rooms(items, it) }.orEmpty())
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RoomsState())
        val authority: String get() = repository.fileAuthority
    }

/** A type by room (canvas "Furniture and household · By room"): replace-new beside used value, and a PDF. */
@Composable
fun RoomsScreen(
    onBack: () -> Unit,
    onOpenItem: (Long) -> Unit,
    viewModel: RoomsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val type = state.type
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(type?.name?.let { "$it by room" }.orEmpty()) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = {
                    IconButton(onClick = {
                        val chosen = type ?: return@IconButton
                        scope.launch {
                            val file =
                                withContext(Dispatchers.IO) {
                                    File(context.cacheDir, "hoardr-${chosen.id}-by-room.pdf").also { out ->
                                        out.outputStream().use { writeRoomsPdf("${chosen.name} by room", state.groups, chosen, it) }
                                    }
                                }
                            val uri = FileProvider.getUriForFile(context, viewModel.authority, file)
                            val send = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            context.startActivity(Intent.createChooser(send, "Share the inventory"))
                        }
                    }, enabled = state.groups.isNotEmpty()) { Icon(Icons.Default.PictureAsPdf, contentDescription = "Export PDF") }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("To replace new", style = MaterialTheme.typography.labelMedium)
                            Text(Money.format(state.groups.sumOf { it.replacement }), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        }
                        Column {
                            Text("Used value", style = MaterialTheme.typography.labelMedium)
                            Text(Money.format(state.groups.sumOf { it.used }), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            if (state.groups.isEmpty()) item { Text("Nothing here yet. Snap a room's furniture to start.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            state.groups.forEach { group ->
                item(key = group.room) {
                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${group.room} · ${group.items.size} items", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(Money.format(group.replacement), style = MaterialTheme.typography.titleSmall)
                        }
                        group.items.forEach { item ->
                            Row(Modifier.fillMaxWidth().clickable { onOpenItem(item.id) }.padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(item.name, Modifier.weight(1f))
                                Text(item.value?.let(Money::format) ?: "—")
                            }
                        }
                        HorizontalDivider(Modifier.padding(top = 6.dp))
                    }
                }
            }
        }
    }
}
