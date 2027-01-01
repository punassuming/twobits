package com.shelfsnap.app.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.shelfsnap.app.R
import com.shelfsnap.app.data.chat.ItemChatMessage
import com.shelfsnap.app.data.chat.ItemChatRoute
import com.shelfsnap.app.data.chat.ItemField
import com.shelfsnap.app.data.chat.ItemFieldChange
import com.shelfsnap.app.data.model.displayTitle
import com.twobits.design.components.TwoBitsTopAppBar

/**
 * Tell me more: a chat on one item. What the person says is written into the item's fields and
 * listings, and each reply lists what changed with an Undo. [onBack] says whether the saved item
 * changed, so the item screen reads it again.
 */
@Composable
fun ItemChatScreen(
    itemId: Long,
    onBack: (changed: Boolean) -> Unit,
    onResearchAgain: () -> Unit,
    viewModel: ItemChatViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()
    LaunchedEffect(itemId) { viewModel.load(itemId) }
    BackHandler { onBack(uiState.changedItem) }
    var draft by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    val rows = uiState.messages.size + if (uiState.sending) 1 else 0
    LaunchedEffect(rows) { if (rows > 0) listState.animateScrollToItem(rows - 1) }

    Scaffold(
        topBar = {
            TwoBitsTopAppBar(
                title = stringResource(R.string.item_chat_title),
                subtitle = uiState.item?.displayTitle,
                onNavigateBack = { onBack(uiState.changedItem) },
                actions = {
                    if (uiState.messages.isNotEmpty()) {
                        IconButton(onClick = viewModel::clear, enabled = !uiState.sending) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = stringResource(R.string.item_chat_clear))
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding(),
        ) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (uiState.messages.isEmpty() && !uiState.sending) {
                    Text(
                        text = stringResource(R.string.item_chat_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.Center).padding(32.dp),
                    )
                }
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(uiState.messages, key = { it.id }) { message ->
                        ChatBubble(
                            message = message,
                            canUndo = !uiState.sending,
                            onUndo = { viewModel.undo(message.id) },
                            onResearchAgain = onResearchAgain,
                        )
                    }
                    if (uiState.sending) {
                        item(key = "thinking") { ThinkingBubble() }
                    }
                }
            }
            HorizontalDivider()
            val unavailable = uiState.route as? ItemChatRoute.Unavailable
            Column(Modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text(stringResource(R.string.item_chat_placeholder)) },
                        maxLines = 5,
                        enabled = unavailable == null,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                        keyboardActions =
                            KeyboardActions(
                                onSend = {
                                    viewModel.send(draft)
                                    draft = ""
                                },
                            ),
                    )
                    IconButton(
                        onClick = {
                            viewModel.send(draft)
                            draft = ""
                        },
                        enabled = draft.isNotBlank() && !uiState.sending && unavailable == null,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.item_chat_send))
                    }
                }
                val routeLine =
                    when (val route = uiState.route) {
                        is ItemChatRoute.Unavailable -> route.reason
                        is ItemChatRoute.Pro -> stringResource(R.string.item_chat_via_pro)
                        is ItemChatRoute.OwnKey -> stringResource(R.string.item_chat_via_key)
                        is ItemChatRoute.OnDevice -> stringResource(R.string.item_chat_via_phone)
                        null -> null
                    }
                if (routeLine != null) {
                    Text(
                        text = routeLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (unavailable != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatBubble(
    message: ItemChatMessage,
    canUndo: Boolean,
    onUndo: () -> Unit,
    onResearchAgain: () -> Unit,
) {
    val fromUser = message.fromUser
    Box(Modifier.fillMaxWidth(), contentAlignment = if (fromUser) Alignment.CenterEnd else Alignment.CenterStart) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color =
                when {
                    fromUser -> MaterialTheme.colorScheme.primaryContainer
                    message.isError -> MaterialTheme.colorScheme.errorContainer
                    else -> MaterialTheme.colorScheme.surfaceVariant
                },
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (message.text.isNotBlank()) {
                    Text(message.text, style = MaterialTheme.typography.bodyMedium)
                }
                if (message.changes.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.item_chat_changed_n, message.changes.size),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    message.changes.forEach { change -> ChangeLine(change, message.undone) }
                    if (message.undone) {
                        Text(
                            text = stringResource(R.string.item_chat_undone),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    } else {
                        TextButton(onClick = onUndo, enabled = canUndo, contentPadding = PaddingValues(horizontal = 0.dp)) {
                            Text(stringResource(R.string.undo))
                        }
                    }
                }
                if (message.researchOutOfDate && !message.undone) {
                    Spacer(Modifier.height(4.dp))
                    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.tertiaryContainer) {
                        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                            Text(
                                text = stringResource(R.string.item_chat_research_stale),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                            TextButton(onClick = onResearchAgain, contentPadding = PaddingValues(horizontal = 0.dp)) {
                                Text(stringResource(R.string.item_chat_research_again))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One changed field: its label and new value, shortened for long text. */
@Composable
private fun ChangeLine(
    change: ItemFieldChange,
    undone: Boolean,
) {
    val value = displayValue(change.key, change.after).ifBlank { "(cleared)" }
    Text(
        text = "${change.label}: $value",
        style = MaterialTheme.typography.bodySmall,
        color = if (undone) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

/** How a changed value reads: condition names in sentence case, the rest as they are. */
internal fun displayValue(
    key: String,
    value: String,
): String = if (key == ItemField.CONDITION.key) value.lowercase().replaceFirstChar { it.uppercase() } else value

@Composable
private fun ThinkingBubble() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(start = 4.dp),
    ) {
        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        Text(
            text = stringResource(R.string.item_chat_thinking),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
