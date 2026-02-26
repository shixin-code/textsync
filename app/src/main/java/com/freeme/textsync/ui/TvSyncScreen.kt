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
import androidx.compose.material3.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.items
import androidx.tv.material3.ExperimentalTvMaterial3Api
import com.freeme.textsync.R
import com.freeme.textsync.data.local.entity.SyncItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvSyncScreen(viewModel: SyncViewModel) {
    val items by viewModel.activeItems.collectAsState()

    TvSyncContent(
        items = items,
        onDeleteItem = { viewModel.deleteItem(it) }
    )
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvSyncContent(
    items: List<SyncItem>,
    onDeleteItem: (String) -> Unit
) {
    val context = LocalContext.current
    var showActionMenuForItem by remember { mutableStateOf<SyncItem?>(null) }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
            // 列表内容
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                // 仅显示同步数据列表（TV端主要用于查看与复制，不提供输入入口）
                items(items, key = { it.id }) { item ->
                    TvSyncCard(item = item, onClick = { showActionMenuForItem = item })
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
            onDelete = {
                onDeleteItem(item.id)
                showActionMenuForItem = null
            },
            onDismiss = { showActionMenuForItem = null }
        )
    }
}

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
                    Button(
                        onClick = { onDelete() },
                            modifier = Modifier.fillMaxWidth(),
                            colors =
                                ButtonDefaults.buttonColors(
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
        TvSyncContent(
            items = listOf(
                SyncItem(id = "1", content = "这是一条来自手机的测试文本，用于在 TV 端预览 UI 效果。", updatedAt = System.currentTimeMillis()),
                SyncItem(id = "2", content = "https://www.example.com\n这是一个带有换行的较长链接示例。", updatedAt = System.currentTimeMillis() - 600000),
                SyncItem(id = "3", content = "短消息", updatedAt = System.currentTimeMillis() - 3600000)
            ),
            onDeleteItem = {}
        )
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
