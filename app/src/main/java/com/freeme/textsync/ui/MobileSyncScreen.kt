package com.freeme.textsync.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.freeme.textsync.data.local.entity.SyncItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileSyncScreen(viewModel: SyncViewModel) {
    val items by viewModel.activeItems.collectAsState()
    val nodes by viewModel.discoveredNodes.collectAsState()
    val boundPort by viewModel.boundPort.collectAsState()
    val isNetworkAvailable by viewModel.isNetworkAvailable.collectAsState()
    val context = LocalContext.current

    var showAddDialog by remember { mutableStateOf(false) }
    var editItem by remember { mutableStateOf<SyncItem?>(null) }

    Scaffold(
            topBar = {
                TopAppBar(
                        title = {
                            Column {
                                Text("云剪贴板 (手机端)")
                                Text(
                                        text = "v${com.freeme.textsync.BuildConfig.VERSION_NAME}",
                                        style = MaterialTheme.typography.labelSmall
                                )
                            }
                        },
                        colors =
                                TopAppBarDefaults.topAppBarColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        titleContentColor = MaterialTheme.colorScheme.primary
                                )
                )
            },
            floatingActionButton = {
                FloatingActionButton(onClick = { showAddDialog = true }) {
                    Icon(Icons.Filled.Add, contentDescription = "Add Text")
                }
            }
    ) { paddingValues ->
        Column(modifier = Modifier.fillMaxSize().padding(paddingValues)) {
            // 节点连接状态栏
            Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                            text = if (isNetworkAvailable) "🟢 Wi-Fi 已连接" else "🔴 Wi-Fi 已断开",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color =
                                    if (isNetworkAvailable) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.error
                    )
                    Text(
                            text = "服务端口：${boundPort ?: "未启动"} ｜ 在线节点：${nodes.size}",
                            style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            // 同步项目流
            if (items.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("暂无同步数据", style = MaterialTheme.typography.bodyLarge)
                }
            } else {
                LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(items, key = { it.id }) { item ->
                        SwipeableSyncCard(
                                item = item,
                                onCopy = { copyToClipboard(context, it) },
                                onEdit = { editItem = it },
                                onDelete = { viewModel.deleteItem(it) }
                        )
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        InputDialog(
                title = "新建同步文本",
                initialText = "",
                onConfirm = { text ->
                    viewModel.addItem(text)
                    showAddDialog = false
                },
                onDismiss = { showAddDialog = false }
        )
    }

    editItem?.let { item ->
        InputDialog(
                title = "修改同步文本",
                initialText = item.content,
                onConfirm = { text ->
                    viewModel.updateItem(item.id, text)
                    editItem = null
                },
                onDismiss = { editItem = null }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeableSyncCard(
        item: SyncItem,
        onCopy: (String) -> Unit,
        onEdit: (SyncItem) -> Unit,
        onDelete: (String) -> Unit
) {
    val dismissState =
            rememberSwipeToDismissBoxState(
                    confirmValueChange = { dismissValue ->
                        if (dismissValue == SwipeToDismissBoxValue.EndToStart) {
                            onDelete(item.id)
                            true
                        } else {
                            false
                        }
                    }
            )

    SwipeToDismissBox(
            state = dismissState,
            enableDismissFromStartToEnd = false,
            enableDismissFromEndToStart = true,
            backgroundContent = {
                val color = MaterialTheme.colorScheme.errorContainer
                Box(
                        modifier = Modifier.fillMaxSize().padding(vertical = 4.dp),
                        contentAlignment = Alignment.CenterEnd
                ) {
                    Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Delete",
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(end = 16.dp)
                    )
                }
            },
            content = {
                Card(
                        modifier = Modifier.fillMaxWidth().clickable { onCopy(item.content) },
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
                                Icon(Icons.Filled.Edit, contentDescription = "Edit")
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                                text = "最后同步时间: ${formatTimestamp(item.updatedAt)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
    )
}

@Composable
fun InputDialog(
        title: String,
        initialText: String,
        onConfirm: (String) -> Unit,
        onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf(initialText) }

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
            confirmButton = { TextButton(onClick = { onConfirm(text) }) { Text("确定") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

private fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText("TextSync", text)
    clipboard.setPrimaryClip(clip)
    Toast.makeText(context, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
}

private fun formatTimestamp(timestamp: Long): String {
    val sdf = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())
    return sdf.format(Date(timestamp))
}
