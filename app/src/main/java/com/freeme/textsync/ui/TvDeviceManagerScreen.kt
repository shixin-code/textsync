package com.freeme.textsync.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.material3.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.tv.material3.ExperimentalTvMaterial3Api
import com.freeme.textsync.R
import com.freeme.textsync.data.local.entity.DeviceAuth
import com.freeme.textsync.network.DiscoveredNode
import com.freeme.textsync.network.model.DeviceInfo

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvDeviceManagerScreen(viewModel: DeviceManagerViewModel) {
    val pairedDevices by viewModel.pairedDevices.collectAsState()
    val availableDevices by viewModel.availableDevices.collectAsState()
    val blockedDevices by viewModel.blockedDevices.collectAsState()
    val pendingRequests by viewModel.pendingRequests.collectAsState()
    val sentRequests by viewModel.sentRequests.collectAsState()

    TvDeviceManagerContent(
        pairedDevices = pairedDevices,
        availableDevices = availableDevices,
        blockedDevices = blockedDevices,
        pendingRequests = pendingRequests,
        sentRequests = sentRequests,
        onPair = { viewModel.requestPairing(it) },
        onCancel = { viewModel.cancelConnectionRequest(it) },
        onAccept = { id, name -> viewModel.handleConnectionRequest(id, name, ConnectionAction.ALLOW) },
        onReject = { id, name -> viewModel.handleConnectionRequest(id, name, ConnectionAction.REJECT) },
        onBlock = { id, name -> viewModel.handleConnectionRequest(id, name, ConnectionAction.BLOCK) },
        onUnpair = { viewModel.unpairDevice(it) },
        onUnblock = { viewModel.unblockDevice(it) }
    )
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvDeviceManagerContent(
    pairedDevices: List<PairedDeviceItem>,
    availableDevices: List<DiscoveredNode>,
    blockedDevices: List<DeviceAuth>,
    pendingRequests: Map<String, DeviceInfo>,
    sentRequests: Set<String>,
    onPair: (DiscoveredNode) -> Unit,
    onCancel: (String) -> Unit,
    onAccept: (String, String) -> Unit,
    onReject: (String, String) -> Unit,
    onBlock: (String, String) -> Unit,
    onUnpair: (String) -> Unit,
    onUnblock: (String) -> Unit
) {
    var showActionMenuForDevice by remember { mutableStateOf<TvActionMenuTarget?>(null) }

    val isEmpty = pairedDevices.isEmpty() && availableDevices.isEmpty() && blockedDevices.isEmpty()

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
            if (isEmpty) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.empty_device_list),
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    // ── 已保存分段 ──
                    if (pairedDevices.isNotEmpty()) {
                        item(key = "header_saved") {
                            TvSectionHeader(stringResource(R.string.section_saved))
                        }
                        items(pairedDevices, key = { "paired_${it.auth.deviceId}" }) { item ->
                            val deviceId = item.auth.deviceId
                            val isPending = pendingRequests.containsKey(deviceId)
                            val isWaiting = sentRequests.contains(deviceId)

                            val statusText = when {
                                isWaiting -> stringResource(R.string.tv_status_waiting)
                                isPending -> stringResource(R.string.tv_status_pending)
                                item.isOnline -> "🔗 " + stringResource(R.string.tv_status_connected)
                                else -> "⚫ " + stringResource(R.string.tv_status_saved)
                            }

                            TvDeviceCard(
                                name = item.auth.deviceName,
                                deviceId = item.auth.deviceId,
                                subtitle = if (item.isOnline && item.node != null) "${item.node.ip}:${item.node.port}" else null,
                                statusText = statusText,
                                isHighlighted = item.isOnline,
                                onClick = {
                                    if (!isPending) {
                                        showActionMenuForDevice = TvActionMenuTarget.Paired(item, isPending, isWaiting)
                                    }
                                },
                                bottomContent = {
                                    if (isPending) {
                                        TvActionButtons(
                                            onAccept = { onAccept(deviceId, item.auth.deviceName) },
                                            onReject = { onReject(deviceId, item.auth.deviceName) },
                                            onBlock = { onBlock(deviceId, item.auth.deviceName) }
                                        )
                                    }
                                }
                            )
                        }
                    }

                    // ── 可用设备分段 ──
                    if (availableDevices.isNotEmpty()) {
                        item(key = "header_available") {
                            TvSectionHeader(stringResource(R.string.section_available))
                        }
                        items(availableDevices, key = { "avail_${it.deviceId}" }) { node ->
                            val nodeDeviceId = node.deviceId
                            val isPending = pendingRequests.containsKey(nodeDeviceId)
                            val isWaiting = sentRequests.contains(nodeDeviceId)

                            val statusText = when {
                                isWaiting -> stringResource(R.string.tv_status_waiting)
                                isPending -> stringResource(R.string.tv_status_pending)
                                else -> "🟢 " + stringResource(R.string.tv_status_disconnected)
                            }

                            TvDeviceCard(
                                name = node.name,
                                deviceId = node.deviceId,
                                subtitle = "${node.ip}:${node.port}",
                                statusText = statusText,
                                isHighlighted = false,
                                onClick = {
                                    if (!isPending) {
                                        showActionMenuForDevice = TvActionMenuTarget.Available(node, isPending, isWaiting)
                                    }
                                },
                                bottomContent = {
                                    if (isPending) {
                                        TvActionButtons(
                                            onAccept = { onAccept(nodeDeviceId, node.name) },
                                            onReject = { onReject(nodeDeviceId, node.name) },
                                            onBlock = { onBlock(nodeDeviceId, node.name) }
                                        )
                                    }
                                }
                            )
                        }
                    }

                    // ── 黑名单分段 ──
                    if (blockedDevices.isNotEmpty()) {
                        item(key = "header_blocked") {
                            TvSectionHeader(stringResource(R.string.section_blocked))
                        }
                        items(blockedDevices, key = { "blocked_${it.deviceId}" }) { device ->
                            TvDeviceCard(
                                name = device.deviceName,
                                deviceId = device.deviceId,
                                subtitle = null,
                                statusText = stringResource(R.string.tv_status_blocked),
                                isHighlighted = false,
                                onClick = {
                                    showActionMenuForDevice = TvActionMenuTarget.Blocked(device)
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    // 操作弹窗
    showActionMenuForDevice?.let { target ->
        when (target) {
            is TvActionMenuTarget.Paired -> {
                val deviceId = target.item.auth.deviceId
                TvDeviceActionMenu(
                    deviceName = target.item.auth.deviceName,
                    actions = buildPairedActions(target),
                    onDismiss = { showActionMenuForDevice = null },
                    onAction = { action ->
                        when (action) {
                            TvAction.UNPAIR -> onUnpair(deviceId)
                            TvAction.CANCEL -> onCancel(deviceId)
                            TvAction.ACCEPT -> onAccept(deviceId, target.item.auth.deviceName)
                            TvAction.REJECT -> onReject(deviceId, target.item.auth.deviceName)
                            else -> {}
                        }
                        showActionMenuForDevice = null
                    }
                )
            }
            is TvActionMenuTarget.Available -> {
                val deviceId = target.node.name
                TvDeviceActionMenu(
                    deviceName = target.node.name,
                    actions = buildAvailableActions(target),
                    onDismiss = { showActionMenuForDevice = null },
                    onAction = { action ->
                        when (action) {
                            TvAction.PAIR -> onPair(target.node)
                            TvAction.CANCEL -> onCancel(deviceId)
                            TvAction.ACCEPT -> onAccept(deviceId, target.node.name)
                            TvAction.REJECT -> onReject(deviceId, target.node.name)
                            else -> {}
                        }
                        showActionMenuForDevice = null
                    }
                )
            }
            is TvActionMenuTarget.Blocked -> {
                TvDeviceActionMenu(
                    deviceName = target.device.deviceName,
                    actions = listOf(TvAction.UNBLOCK),
                    onDismiss = { showActionMenuForDevice = null },
                    onAction = { action ->
                        if (action == TvAction.UNBLOCK) onUnblock(target.device.deviceId)
                        showActionMenuForDevice = null
                    }
                )
            }
        }
    }
}

/** TV 分段标题 */
@Composable
fun TvSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
    )
}

/** 通用 TV 设备卡片 */
@Composable
fun TvDeviceCard(
    name: String,
    deviceId: String,
    subtitle: String?,
    statusText: String,
    isHighlighted: Boolean,
    onClick: () -> Unit,
    bottomContent: @Composable ColumnScope.() -> Unit = {}
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.03f else 1f, label = "cardScale")

    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .scale(scale)
            .onFocusChanged { isFocused = it.isFocused }
            .focusable(),
        elevation = CardDefaults.cardElevation(
            defaultElevation = if (isFocused) 8.dp else 2.dp
        )
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 左侧：图标仅与名字+ID居中对齐
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "📱",
                            style = MaterialTheme.typography.headlineMedium,
                            modifier = Modifier.padding(end = 6.dp)
                        )
                        Column {
                            Text(
                                text = name,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = deviceId,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                            )
                        }
                    }
                    if (subtitle != null) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 38.dp)
                        )
                    }
                }
                // 右侧：状态标签
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isHighlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold
                )
            }
            bottomContent()
        }
    }
}

/** TV 端操作按钮组（针对配对请求） */
@Composable
fun TvActionButtons(
    onAccept: () -> Unit,
    onReject: () -> Unit,
    onBlock: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(onClick = onBlock, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
            Text(stringResource(R.string.action_block))
        }
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = onReject, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
            Text(stringResource(R.string.action_reject))
        }
        Spacer(Modifier.width(12.dp))
        Button(
            onClick = onAccept,
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp)
        ) {
            Text(stringResource(R.string.action_accept))
        }
    }
}

// ── 操作菜单相关 ──

enum class TvAction { PAIR, UNPAIR, CANCEL, ACCEPT, REJECT, UNBLOCK }

sealed class TvActionMenuTarget {
    data class Paired(val item: PairedDeviceItem, val isPending: Boolean, val isWaiting: Boolean) : TvActionMenuTarget()
    data class Available(val node: DiscoveredNode, val isPending: Boolean, val isWaiting: Boolean) : TvActionMenuTarget()
    data class Blocked(val device: DeviceAuth) : TvActionMenuTarget()
}

@Composable
private fun buildPairedActions(target: TvActionMenuTarget.Paired): List<TvAction> {
    return when {
        target.isWaiting -> listOf(TvAction.CANCEL)
        target.isPending -> listOf(TvAction.ACCEPT, TvAction.REJECT)
        else -> listOf(TvAction.UNPAIR)
    }
}

@Composable
private fun buildAvailableActions(target: TvActionMenuTarget.Available): List<TvAction> {
    return when {
        target.isWaiting -> listOf(TvAction.CANCEL)
        target.isPending -> listOf(TvAction.ACCEPT, TvAction.REJECT)
        else -> listOf(TvAction.PAIR)
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvDeviceActionMenu(
    deviceName: String,
    actions: List<TvAction>,
    onDismiss: () -> Unit,
    onAction: (TvAction) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tv_device_action_title, deviceName)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                actions.forEach { action ->
                    Button(onClick = { onAction(action) }, modifier = Modifier.fillMaxWidth()) {
                        Text(actionLabel(action))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.tv_action_close))
            }
        }
    )
}

@Composable
private fun actionLabel(action: TvAction): String {
    return when (action) {
        TvAction.PAIR -> stringResource(R.string.tv_action_connect)
        TvAction.UNPAIR -> stringResource(R.string.tv_action_disconnect)
        TvAction.CANCEL -> stringResource(R.string.tv_action_cancel_request)
        TvAction.ACCEPT -> stringResource(R.string.tv_action_accept_request)
        TvAction.REJECT -> stringResource(R.string.tv_action_reject_request)
        TvAction.UNBLOCK -> stringResource(R.string.tv_action_unblock)
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@androidx.compose.ui.tooling.preview.Preview(
    showBackground = true,
    device = "id:tv_1080p",
    name = "Tv Device Manager Preview"
)
@Composable
fun TvDeviceManagerScreenPreview() {
    MaterialTheme {
        TvDeviceManagerContent(
            pairedDevices = listOf(
                PairedDeviceItem(
                    auth = DeviceAuth("Smart TV", "Smart TV", "token123"),
                    isOnline = true,
                    node = DiscoveredNode("192.168.1.50", 8080, "Smart TV", "tv_abc123")
                ),
                PairedDeviceItem(
                    auth = DeviceAuth("Old Box", "Old Box", "token456"),
                    isOnline = false,
                    node = null
                )
            ),
            availableDevices = listOf(
                DiscoveredNode("192.168.1.51", 8080, "Living Room Box", "tv_def456")
            ),
            blockedDevices = listOf(
                DeviceAuth("BadTV", "BadTV", null, isBlocked = true)
            ),
            pendingRequests = emptyMap(),
            sentRequests = setOf("Smart TV"),
            onPair = {},
            onCancel = {},
            onAccept = { _, _ -> },
            onReject = { _, _ -> },
            onBlock = { _, _ -> },
            onUnpair = {},
            onUnblock = {}
        )
    }
}
@OptIn(ExperimentalTvMaterial3Api::class)
@androidx.compose.ui.tooling.preview.Preview(
    showBackground = true,
    device = "id:tv_1080p",
    name = "Tv Device Manager - Pending Request"
)
@Composable
fun TvDeviceManagerPendingPreview() {
    MaterialTheme {
        TvDeviceManagerContent(
            pairedDevices = emptyList(),
            availableDevices = listOf(
                DiscoveredNode("192.168.1.51", 8080, "Guest Phone", "tv_pending_id")
            ),
            blockedDevices = emptyList(),
            pendingRequests = mapOf(
                "tv_pending_id" to DeviceInfo("tv_pending_id", "Guest Phone")
            ),
            sentRequests = emptySet(),
            onPair = {},
            onCancel = {},
            onAccept = { _, _ -> },
            onReject = { _, _ -> },
            onBlock = { _, _ -> },
            onUnpair = {},
            onUnblock = {}
        )
    }
}
