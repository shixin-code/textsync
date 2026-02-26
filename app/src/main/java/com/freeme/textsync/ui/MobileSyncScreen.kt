package com.freeme.textsync.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.freeme.textsync.R
import com.freeme.textsync.data.local.entity.SyncItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MobileSyncScreen(viewModel: SyncViewModel) {
    val items by viewModel.activeItems.collectAsState()

    MobileSyncContent(
        items = items,
        onAddItem = { viewModel.addItem(it) },
        onDeleteItem = { viewModel.deleteItem(it) },
        onUpdateItem = { id, text -> viewModel.updateItem(id, text) },
        onSyncItem = { viewModel.syncItem(it) }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileSyncContent(
    items: List<SyncItem>,
    onAddItem: (String) -> Unit,
    onDeleteItem: (String) -> Unit,
    onUpdateItem: (String, String) -> Unit,
    onSyncItem: (String) -> Unit
) {
    val context = LocalContext.current
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var editItem by remember { mutableStateOf<SyncItem?>(null) }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddDialog = true }) {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = stringResource(R.string.add_text_desc)
                )
            }
        }
    ) { paddingValues ->
        Column(modifier = Modifier.fillMaxSize().padding(paddingValues)) {
            if (items.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.no_data),
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(items, key = { it.id }) { item ->
                        SyncCard(
                            item = item,
                            onCopy = { copyToClipboard(context, it) },
                            onEdit = { editItem = it },
                            onDelete = { onDeleteItem(it) },
                            onSync = { onSyncItem(it) }
                        )
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        InputDialog(
            title = stringResource(R.string.dialog_add_title),
            initialText = "",
            onConfirm = { text ->
                onAddItem(text)
                showAddDialog = false
            },
            onDismiss = { showAddDialog = false }
        )
    }

    editItem?.let { item ->
        InputDialog(
            title = stringResource(R.string.dialog_edit_title),
            initialText = item.content,
            onConfirm = { text ->
                onUpdateItem(item.id, text)
                editItem = null
            },
            onDismiss = { editItem = null }
        )
    }
}

/** 左滑露出操作按钮（删除 + 同步），点击按钮才执行操作。 使用 pointerInput 手势检测 + animateIntOffsetAsState 实现平滑偏移。 */
@Composable
fun SyncCard(
    item: SyncItem,
        onCopy: (String) -> Unit,
        onEdit: (SyncItem) -> Unit,
        onDelete: (String) -> Unit,
        onSync: (String) -> Unit
) {
    var isRevealed by remember { mutableStateOf(false) }
    val revealWidth = 120.dp
    val offsetX by
        androidx.compose.animation.core.animateIntAsState(
                targetValue = if (isRevealed) -revealWidth.value.toInt() * 3 else 0,
                    label = "cardOffset"
            )

    Box(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))) {
        // 底层：操作按钮区域（右侧）
        Row(
            modifier = Modifier.matchParentSize(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
        ) {
            // 同步按钮
            IconButton(
                onClick = {
                    onSync(item.id)
                        isRevealed = false
                    }
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.action_sync),
                        tint = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            // 删除按钮
            IconButton(
                onClick = {
                    onDelete(item.id)
                        isRevealed = false
                    }
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                        contentDescription = stringResource(R.string.action_delete),
                        tint = MaterialTheme.colorScheme.error
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
        }

        // 上层：主卡片内容
        Card(
            modifier =
                    Modifier.fillMaxWidth()
                            .offset { IntOffset(offsetX, 0) }
                                .pointerInput(Unit) {
                                    detectHorizontalDragGestures(
                                        onDragEnd = { /* 保持当前状态 */},
                                            onHorizontalDrag = { _, dragAmount ->
                                                if (dragAmount < -10) {
                                                    isRevealed = true
                                                } else if (dragAmount > 10) {
                                                    isRevealed = false
                                                }
                                            }
                                    )
                                }
                                .clickable {
                                    if (isRevealed) {
                                        isRevealed = false
                                    } else {
                                        onCopy(item.content)
                                    }
                                },
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = item.content,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { onEdit(item) }) {
                        Icon(
                            Icons.Filled.Edit,
                                contentDescription = stringResource(R.string.action_edit)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text =
                            stringResource(
                                    R.string.last_sync_format,
                                        formatTimestamp(item.updatedAt)
                                ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun InputDialog(
    title: String,
        initialText: String,
        onConfirm: (String) -> Unit,
        onDismiss: () -> Unit
) {
    var text by rememberSaveable { mutableStateOf(initialText) }

    AlertDialog(
        onDismissRequest = onDismiss,
            title = { Text(title) },
            text = {
                OutlinedTextField(
                    value = text,
                        onValueChange = { text = it },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3
                )
            },
            confirmButton = {
                TextButton(onClick = { onConfirm(text) }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
    )
}

private fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText("TextSync", text)
    clipboard.setPrimaryClip(clip)
    Toast.makeText(context, context.getString(R.string.toast_copied), Toast.LENGTH_SHORT).show()
}

private fun formatTimestamp(timestamp: Long): String {
    val sdf = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())
    return sdf.format(Date(timestamp))
}

@androidx.compose.ui.tooling.preview.Preview(showBackground = true, name = "Mobile Sync Screen Preview")
@Composable
fun MobileSyncScreenPreview() {
    MaterialTheme {
        MobileSyncContent(
            items = listOf(
                SyncItem(id = "1", content = "Hello TextSync!", updatedAt = System.currentTimeMillis()),
                SyncItem(id = "2", content = "Another item for preview.", updatedAt = System.currentTimeMillis() - 1000000)
            ),
            onAddItem = {},
            onDeleteItem = {},
            onUpdateItem = { _, _ -> },
            onSyncItem = {}
        )
    }
}
