package com.twobits.hoardr.ui.collection

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.twobits.hoardr.data.HoardItem
import com.twobits.hoardr.domain.Unsorted
import com.twobits.hoardr.domain.fields
import com.twobits.hoardr.domain.groups
import com.twobits.hoardr.domain.photos
import com.twobits.hoardr.domain.replacementKey
import com.twobits.hoardr.domain.totals
import com.twobits.items.ItemType
import com.twobits.items.Money
import java.io.File

/** Hoardr's home (canvas "Hoardr collection"): every item, by type, with totals. */
@Composable
fun CollectionScreen(
    onSnap: (String?) -> Unit,
    onOpenItem: (Long) -> Unit,
    onOpenTypes: () -> Unit,
    onOpenBoxes: () -> Unit,
    onOpenRooms: (String) -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: CollectionViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var exportMenu by remember { mutableStateOf(false) }
    val share: (File) -> Unit = { file ->
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent =
            Intent(Intent.ACTION_SEND)
                .setType(if (file.extension == "zip") "application/zip" else "text/csv")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(intent, "Share your collection"))
    }
    val all = totals(state.all)
    val shownTotals = totals(state.shown)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Hoardr") },
                actions = {
                    IconButton(onClick = onOpenBoxes) { Icon(Icons.Default.Inventory2, contentDescription = "Boxes") }
                    IconButton(onClick = onOpenTypes) { Icon(Icons.Default.Category, contentDescription = "Item types") }
                    Box {
                        IconButton(onClick = { exportMenu = true }) { Icon(Icons.Default.IosShare, contentDescription = "Export") }
                        DropdownMenu(expanded = exportMenu, onDismissRequest = { exportMenu = false }) {
                            DropdownMenuItem(text = { Text("CSV") }, onClick = {
                                exportMenu = false
                                viewModel.export(context, obsidian = false, onReady = share)
                            })
                            DropdownMenuItem(text = { Text("Obsidian vault") }, onClick = {
                                exportMenu = false
                                viewModel.export(context, obsidian = true, onReady = share)
                            })
                        }
                    }
                    IconButton(onClick = onOpenSettings) { Icon(Icons.Default.Settings, contentDescription = "Settings") }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { onSnap(state.typeFilter) },
                icon = { Icon(Icons.Default.AddAPhoto, contentDescription = null) },
                text = { Text("Snap items") },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = state.typeFilter == null, onClick = { viewModel.setFilter(null) }, label = { Text("All ${all.count}") })
                    state.types.forEach { type ->
                        val count = state.all.filter { it.typeId == type.id }.sumOf { it.quantity.coerceAtLeast(1) }
                        if (type.id == Unsorted.ID && count == 0) return@forEach
                        FilterChip(selected = state.typeFilter == type.id, onClick = { viewModel.setFilter(type.id) }, label = { Text("${type.name} $count") })
                    }
                }
            }
            // A type with rooms and a replacement cost (furniture) gets its room-by-room view.
            state.types.firstOrNull { it.id == state.typeFilter && it.replacementKey() != null }?.let { type ->
                item {
                    androidx.compose.material3.OutlinedButton(onClick = { onOpenRooms(type.id) }, modifier = Modifier.fillMaxWidth()) {
                        Text("${type.name} by room, with replacement cost")
                    }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("${shownTotals.count} items in ${shownTotals.typeCount} types", style = MaterialTheme.typography.labelLarge)
                        Text(Money.format(shownTotals.value), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                        Text(
                            if (shownTotals.valued == 0) "No values looked up yet" else "Estimate · ${shownTotals.valued} items valued",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
            item {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = viewModel::setQuery,
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    placeholder = { Text("Search, e.g. blue armchair") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    CollectionLayout.entries.forEachIndexed { i, layout ->
                        SegmentedButton(
                            selected = state.layout == layout,
                            onClick = { viewModel.setLayout(layout) },
                            shape = SegmentedButtonDefaults.itemShape(i, CollectionLayout.entries.size),
                        ) { Text(layout.name.lowercase().replaceFirstChar { it.uppercase() }) }
                    }
                }
            }
            if (state.all.isEmpty()) {
                item {
                    Text(
                        "Nothing here yet. Snap a photo of one thing, or a shelf of CDs by their spines, and Hoardr lists each item with what it's worth.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            groups(state.shown, state.types, state.groupBy).forEach { group ->
                item(key = "head-${group.title}") {
                    Row(Modifier.padding(top = 6.dp)) {
                        Text("${group.title} · ${group.count}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        if (group.valued > 0) Text("${Money.format(group.value)} est.", style = MaterialTheme.typography.titleSmall)
                    }
                }
                if (state.layout == CollectionLayout.CARDS) {
                    items(group.items.chunked(2), key = { row -> "cards-${row.first().id}" }) { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { ItemCard(it, Modifier.weight(1f)) { onOpenItem(it.id) } }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                } else {
                    items(group.items, key = { it.id }) { item -> ItemRow(item, state.types.firstOrNull { it.id == item.typeId }) { onOpenItem(item.id) } }
                }
            }
            item { Spacer(Modifier.height(80.dp)) }
        }
    }
}

/** Two of the type's fields to show beside the name: the ones its view sorts and groups by first. */
internal fun previewFields(
    item: HoardItem,
    type: ItemType?,
): String {
    val fields = item.fields()
    val order = (listOfNotNull(type?.views?.firstOrNull()?.sort, type?.views?.firstOrNull()?.groupBy) + (type?.fields?.map { it.key } ?: fields.keys))
    return order
        .distinct()
        .mapNotNull { key -> fields[key]?.takeIf { it.isNotBlank() && it != item.name } }
        .take(2)
        .joinToString(" · ")
}

@Composable
private fun ItemRow(
    item: HoardItem,
    type: ItemType?,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item.photos().firstOrNull()?.let { path ->
            AsyncImage(model = File(path), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)))
        }
        Column(Modifier.weight(1f)) {
            Text(if (item.quantity > 1) "${item.name} × ${item.quantity}" else item.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            previewFields(item, type).takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        item.value?.let { Text(Money.format(it), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium) }
    }
}

@Composable
private fun ItemCard(
    item: HoardItem,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Card(modifier = modifier.clickable(onClick = onClick), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column {
            val photo = item.photos().firstOrNull()
            if (photo != null) {
                AsyncImage(model = File(photo), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
            } else {
                Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) { Icon(Icons.Default.Category, contentDescription = null) }
            }
            Column(Modifier.padding(10.dp)) {
                Text(item.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                item.value?.let { Text(Money.format(it), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}
