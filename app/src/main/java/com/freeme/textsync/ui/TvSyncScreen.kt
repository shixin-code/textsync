package com.freeme.textsync.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.foundation.lazy.list.TvLazyColumn
import androidx.tv.foundation.lazy.list.items
import androidx.tv.material3.*
import com.freeme.textsync.R
import com.freeme.textsync.data.local.entity.SyncItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvSyncScreen(viewModel: SyncViewModel) {
    val items by viewModel.activeItems.collectAsState()
    val nodes by viewModel.discoveredNodes.collectAsState()
    val boundPort by viewModel.boundPort.collectAsState()
    val context = LocalContext.current

    var showActionMenuForItem by remember { mutableStateOf<SyncItem?>(null) }
    var editItem by remember { mutableStateOf<SyncItem?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.app_name_tv),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "v${com.freeme.textsync.BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Button(onClick = { showAddDialog = true }) {
                    Text(stringResource(R.string.btn_add))
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // State Info
            Text(
                text =
                        stringResource(
                                R.string.tv_service_format,
                                    nodes.size,
                                    boundPort ?: stringResource(R.string.tv_unassigned)
                            ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(24.dp))

            // Content List
            if (items.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.tv_empty_hint),
                            style = MaterialTheme.typography.bodyLarge
                    )
                }
            } else {
                TvLazyColumn(
                    contentPadding = PaddingValues(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxSize()
                ) {
                    items(items, key = { it.id }) { item ->
                        TvSyncCard(item = item, onClick = { showActionMenuForItem = item })
                    }
                }
            }
        }
    }

    showActionMenuForItem?.let { item ->
        TvActionMenu(
            item = item,
                onCopy = {
                    copyToClipboard(context, it)
                    showActionMenuForItem = null
                },
                onEdit = {
                    editItem = item
                    showActionMenuForItem = null
                },
                onDelete = {
                    viewModel.deleteItem(item.id)
                    showActionMenuForItem = null
                },
                onDismiss = { showActionMenuForItem = null }
        )
    }

    // 复用已建立好的基础输入弹窗
    if (showAddDialog) {
        InputDialog(
            title = stringResource(R.string.btn_add),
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
            title = stringResource(R.string.action_edit),
                initialText = item.content,
                onConfirm = { text ->
                    viewModel.updateItem(item.id, text)
                    editItem = null
                },
                onDismiss = { editItem = null }
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvSyncCard(item: SyncItem, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = item.content,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = formatTimestamp(item.updatedAt),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// 模拟电视遥控器的弹出选择菜单
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvActionMenu(
    item: SyncItem,
        onCopy: (String) -> Unit,
        onEdit: () -> Unit,
        onDelete: () -> Unit,
        onDismiss: () -> Unit
) {
    /*
      在现实 Android TV 中此处理应使用原生 AlertDialog 包裹多个带 Focus 属性的 Button，
      为了复用演示方便，使用基于 Phone Compose 改造的对话框表示。
    */
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
            title = { androidx.compose.material3.Text(stringResource(R.string.tv_menu_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onCopy(item.content) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.tv_action_copy))
                    }
                    Button(onClick = { onEdit() }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.action_edit))
                    }
                    Button(
                        onClick = { onDelete() },
                            modifier = Modifier.fillMaxWidth(),
                            colors =
                                ButtonDefaults.colors(
                                        containerColor = MaterialTheme.colorScheme.error
                                    )
                    ) {
                        Text(
                            stringResource(R.string.action_delete),
                                color = MaterialTheme.colorScheme.onError
                        )
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = onDismiss) {
                    androidx.compose.material3.Text(stringResource(R.string.cancel))
                }
            }
    )
}

private fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText("TextSync TV", text)
    clipboard.setPrimaryClip(clip)
    Toast.makeText(context, context.getString(R.string.tv_toast_copied), Toast.LENGTH_SHORT).show()
}

private fun formatTimestamp(timestamp: Long): String {
    val sdf = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())
    return sdf.format(Date(timestamp))
}

@OptIn(ExperimentalTvMaterial3Api::class)
@androidx.compose.ui.tooling.preview.Preview(
    showBackground = true,
    device = "id:tv_1080p", // 使用 TV 设备的预览尺寸
    name = "TvSyncScreen Preview"
)
@Composable
fun TvSyncScreenPreview() {
    MaterialTheme {
        // 创建模拟数据供预览使用
        val mockItems = listOf(
            SyncItem(id = "1", content = "这是一条来自手机的测试文本，用于在 TV 端预览 UI 效果。", updatedAt = System.currentTimeMillis()),
            SyncItem(id = "2", content = "https://www.example.com\n这是一个带有换行的较长链接示例。", updatedAt = System.currentTimeMillis() - 600000),
            SyncItem(id = "3", content = "短消息", updatedAt = System.currentTimeMillis() - 3600000)
        )

        // 提取一个无状态的 (Stateless) 版本以便于预览，或者构造临时的 ViewModel 状态。
        // 由于 TvSyncScreen 强依赖 ViewModel，为了快速预览，我们可以使用假的状态变量覆盖主体内容。
        // 更优雅的做法是将 TvSyncScreen 拆分为 Stateful 和 Stateless 两个函数。
        // 为了目前仅预览卡片和大致布局，下面采用近似的静态结构：
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = stringResource(R.string.app_name_tv),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "v1.0.0-preview",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(onClick = { }) { Text(stringResource(R.string.btn_add)) }
                }

                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "局域网服务运行中: 2 个节点在线，端口: 8080",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(24.dp))

                TvLazyColumn(
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(mockItems, key = { it.id }) { item ->
                        TvSyncCard(item = item, onClick = {})
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@androidx.compose.ui.tooling.preview.Preview(showBackground = true)
@Composable
fun TvSyncCardPreview() {
    MaterialTheme {
        TvSyncCard(
            item = SyncItem(
                id = "0",
                content = "这是一个独立的 TV 卡片预览样本。",
                updatedAt = System.currentTimeMillis()
            ),
            onClick = {}
        )
    }
}
