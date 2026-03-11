package com.freeme.textsync.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.pulltorefresh.PullToRefreshContainer
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.freeme.textsync.R
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import com.freeme.textsync.data.local.entity.DeviceAuth
import com.freeme.textsync.network.DiscoveredNode
import com.freeme.textsync.network.model.DeviceInfo
import com.freeme.textsync.ui.event.UiEvent

@Composable
fun DeviceManagerScreen(viewModel: DeviceManagerViewModel, onBroadcastOnline: () -> Unit = {}) {
    val pairedDevices by viewModel.pairedDevices.collectAsState()
    val availableDevices by viewModel.availableDevices.collectAsState()
    val blockedDevices by viewModel.blockedDevices.collectAsState()
    val pendingRequests by viewModel.pendingRequests.collectAsState()
    val sentRequests by viewModel.sentRequests.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()


    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    // 订阅一次性 UI 事件
    LaunchedEffect(Unit) {
        viewModel.uiEvents.collect { event ->
            when (event) {
                is UiEvent.ShowSnackbar -> {
                    snackbarHostState.showSnackbar(event.message)
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        DeviceManagerContent(
            pairedDevices = pairedDevices,
            availableDevices = availableDevices,
            blockedDevices = blockedDevices,
            pendingRequests = pendingRequests,
            sentRequests = sentRequests,
            onPairClick = { viewModel.requestPairing(it) },
            onCancelClick = { viewModel.cancelConnectionRequest(it) },
            onAcceptClick = { deviceId, name ->
                viewModel.handleConnectionRequest(deviceId, name, ConnectionAction.ALLOW)
            },
            onRejectClick = { deviceId, name ->
                viewModel.handleConnectionRequest(deviceId, name, ConnectionAction.REJECT)
            },
            onUnpairClick = { viewModel.unpairDevice(it) },
            onUnblockClick = { viewModel.unblockDevice(it) },
            onBlockClick = { deviceId, name ->
                viewModel.handleConnectionRequest(deviceId, name, ConnectionAction.BLOCK)
            },
            isRefreshing = isRefreshing,
            onRefresh = {
                viewModel.refresh()
                onBroadcastOnline()
            }
        )

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceManagerContent(
    pairedDevices: List<PairedDeviceItem>,
    availableDevices: List<DiscoveredNode>,
    blockedDevices: List<DeviceAuth>,
    pendingRequests: Map<String, DeviceInfo>,
    sentRequests: Set<String>,
    onPairClick: (DiscoveredNode) -> Unit,
    onCancelClick: (String) -> Unit,
    onAcceptClick: (String, String) -> Unit,
    onRejectClick: (String, String) -> Unit,
    onUnpairClick: (String) -> Unit,
    onUnblockClick: (String) -> Unit,
    onBlockClick: (String, String) -> Unit,
    isRefreshing: Boolean,
    onRefresh: () -> Unit
) {
    val isEmpty = pairedDevices.isEmpty() && availableDevices.isEmpty() && blockedDevices.isEmpty()

    val pullRefreshState = rememberPullToRefreshState()
    if (pullRefreshState.isRefreshing) {
        LaunchedEffect(true) {
            onRefresh()
        }
    }
    LaunchedEffect(isRefreshing) {
        if (isRefreshing) pullRefreshState.startRefresh()
        else pullRefreshState.endRefresh()
    }

    Box(modifier = Modifier.fillMaxSize().nestedScroll(pullRefreshState.nestedScrollConnection)) {
        // 内容层：增加位移动画
        Box(modifier = Modifier.fillMaxSize().graphicsLayer {
            translationY = pullRefreshState.verticalOffset
        }) {
            if (isEmpty) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        stringResource(R.string.empty_device_list),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    // ── 已保存分段 ──
                    if (pairedDevices.isNotEmpty()) {
                        item(key = "header_saved") {
                            SectionHeader(stringResource(R.string.section_saved))
                        }
                        items(pairedDevices, key = { "paired_${it.auth.deviceId}" }) { item ->
                            val deviceId = item.auth.deviceId
                            val isPending = pendingRequests.containsKey(deviceId)
                            val isWaiting = sentRequests.contains(deviceId)

                            PairedDeviceCard(
                                item = item,
                                isPending = isPending,
                                isWaiting = isWaiting,
                                onUnpairClick = { onUnpairClick(deviceId) },
                                onCancelClick = { onCancelClick(deviceId) },
                                onAcceptClick = { onAcceptClick(deviceId, item.auth.deviceName) },
                                onRejectClick = { onRejectClick(deviceId, item.auth.deviceName) },
                                onBlockClick = { onBlockClick(deviceId, item.auth.deviceName) }
                            )
                        }
                    }

                    // ── 可用设备分段 ──
                    if (availableDevices.isNotEmpty()) {
                        item(key = "header_available") {
                            SectionHeader(stringResource(R.string.section_available))
                        }
                        items(availableDevices, key = { "avail_${it.deviceId}" }) { node ->
                            val deviceId = node.deviceId
                            val isPending = pendingRequests.containsKey(deviceId)
                            val isWaiting = sentRequests.contains(deviceId)

                            AvailableDeviceCard(
                                node = node,
                                isPending = isPending,
                                isWaiting = isWaiting,
                                onPairClick = { onPairClick(node) },
                                onCancelClick = { onCancelClick(deviceId) },
                                onAcceptClick = { onAcceptClick(deviceId, node.name) },
                                onRejectClick = { onRejectClick(deviceId, node.name) },
                                onBlockClick = { onBlockClick(deviceId, node.name) }
                            )
                        }
                    }

                    // ── 黑名单分段 ──
                    if (blockedDevices.isNotEmpty()) {
                        item(key = "header_blocked") {
                            SectionHeader(stringResource(R.string.section_blocked))
                        }
                        items(blockedDevices, key = { "blocked_${it.deviceId}" }) { device ->
                            BlockedDeviceCard(
                                device = device,
                                onUnblockClick = { onUnblockClick(device.deviceId) }
                            )
                        }
                    }
                }
            }
        }

        // 刷新指示器及提示文本
        Box(modifier = Modifier.align(Alignment.TopCenter)) {
            val density = LocalDensity.current
            PullToRefreshContainer(
                state = pullRefreshState,
                modifier = Modifier.align(Alignment.TopCenter)
            )
            if (pullRefreshState.verticalOffset > 0f) {
                Text(
                    text = stringResource(R.string.pull_to_refresh_broadcast_hint),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .graphicsLayer {
                            // 处于刷新圈圈上方紧挨着并预留自身高度的安全距离
                            translationY = pullRefreshState.verticalOffset - with(density) { 72.dp.toPx() }
                            alpha = (pullRefreshState.verticalOffset / 100f).coerceIn(0f, 1f)
                        }
                )
            }
        }
    }
}

/** 分段标题 */
@Composable
fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
    )
}

// ══════════════════════════════════════════════════════
// 滑动操作按钮组件
// ══════════════════════════════════════════════════════

@Composable
fun SwipeActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    contentColor: Color = MaterialTheme.colorScheme.onErrorContainer
) {
    Box(
        modifier = Modifier
            .fillMaxHeight()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

// ══════════════════════════════════════════════════════
// 通用：可左划的设备卡片容器
// ══════════════════════════════════════════════════════

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeableDeviceCard(
    actionBackgroundColor: Color = MaterialTheme.colorScheme.errorContainer,
    actions: @Composable RowScope.() -> Unit,
    content: @Composable () -> Unit
) {
    var actionWidth by remember { mutableFloatStateOf(0f) }
    val offsetX = remember { Animatable(0f) }
    val coroutineScope = rememberCoroutineScope()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(actionWidth) {
                detectHorizontalDragGestures(
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        if (actionWidth > 0f) {
                            val newOffset = (offsetX.value + dragAmount).coerceIn(-actionWidth, 0f)
                            coroutineScope.launch { offsetX.snapTo(newOffset) }
                        }
                    },
                    onDragEnd = {
                        val target = if (offsetX.value < -actionWidth / 2) -actionWidth else 0f
                        coroutineScope.launch { offsetX.animateTo(target) }
                    },
                    onDragCancel = {
                        coroutineScope.launch { offsetX.animateTo(0f) }
                    }
                )
            }
    ) {
        // Actions background
        Box(
            modifier = Modifier
                .matchParentSize()
                .padding(bottom = 2.dp) // 给阴影留点空间，或者跟随卡片修饰
                .clip(CardDefaults.shape)
                .background(actionBackgroundColor),
            contentAlignment = Alignment.CenterEnd
        ) {
            Row(
                modifier = Modifier
                    .fillMaxHeight()
                    .onSizeChanged { actionWidth = it.width.toFloat() },
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
                content = actions
            )
        }

        // Foreground content
        Box(
            modifier = Modifier.offset { IntOffset(offsetX.value.roundToInt(), 0) }
        ) {
            content()
        }
    }
}

// ══════════════════════════════════════════════════════
// 设备信息行布局（图标 + 名字/ID + 状态右侧）
// ══════════════════════════════════════════════════════

@Composable
fun DeviceInfoRow(
    deviceName: String,
    deviceId: String,
    ipPort: String? = null,
    statusText: String,
    statusColor: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 左侧：图标仅与名字+ID居中对齐，IP在下方
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "📱",
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.padding(end = 6.dp)
                )
                Column {
                    Text(
                        text = deviceName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = deviceId,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    )
                }
            }
            if (ipPort != null) {
                Text(
                    text = ipPort,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 38.dp) // 与名字左对齐（图标宽度+间距）
                )
            }
        }
        // 右侧：状态标签
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelMedium,
                color = statusColor,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

// ══════════════════════════════════════════════════════
// 已保存（已配对）设备卡片
// ══════════════════════════════════════════════════════

@Composable
fun PairedDeviceCard(
    item: PairedDeviceItem,
    isPending: Boolean,
    isWaiting: Boolean,
    onUnpairClick: () -> Unit,
    onCancelClick: () -> Unit,
    onAcceptClick: () -> Unit,
    onRejectClick: () -> Unit,
    onBlockClick: () -> Unit
) {
    val statusText: String
    val statusColor: Color
    when {
        isWaiting -> {
            statusText = stringResource(R.string.status_waiting)
            statusColor = MaterialTheme.colorScheme.tertiary
        }
        isPending -> {
            statusText = stringResource(R.string.status_pending)
            statusColor = MaterialTheme.colorScheme.primary
        }
        item.isOnline -> {
            statusText = "🔗 " + stringResource(R.string.status_paired)
            statusColor = MaterialTheme.colorScheme.primary
        }
        else -> {
            statusText = "⚫ " + stringResource(R.string.status_saved)
            statusColor = MaterialTheme.colorScheme.onSurfaceVariant
        }
    }

    SwipeableDeviceCard(
        actions = {
            when {
                isWaiting -> {
                    SwipeActionButton(
                        icon = androidx.compose.material.icons.Icons.Default.Close,
                        label = stringResource(R.string.cancel),
                        onClick = onCancelClick
                    )
                }
                isPending -> {
                    // 操作按钮已移至主视图
                }
                else -> {
                    SwipeActionButton(
                        icon = Icons.Default.Delete,
                        label = stringResource(R.string.action_unpair),
                        onClick = onUnpairClick
                    )
                }
            }
        }
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column {
                DeviceInfoRow(
                    deviceName = item.auth.deviceName,
                    deviceId = item.auth.deviceId,
                    ipPort = if (item.isOnline && item.node != null) "${item.node.ip}:${item.node.port}" else null,
                    statusText = statusText,
                    statusColor = statusColor
                )
                if (isPending) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onBlockClick, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                            Text(stringResource(R.string.action_block))
                        }
                        TextButton(onClick = onRejectClick, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                            Text(stringResource(R.string.action_reject))
                        }
                        Button(
                            onClick = onAcceptClick,
                            modifier = Modifier.padding(start = 8.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Text(stringResource(R.string.action_accept))
                        }
                    }
                }
            }
        }
    }
}

// ══════════════════════════════════════════════════════
// 可用设备卡片（在线但未配对）
// ══════════════════════════════════════════════════════

@Composable
fun AvailableDeviceCard(
    node: DiscoveredNode,
    isPending: Boolean,
    isWaiting: Boolean,
    onPairClick: () -> Unit,
    onCancelClick: () -> Unit,
    onAcceptClick: () -> Unit,
    onRejectClick: () -> Unit,
    onBlockClick: () -> Unit
) {
    val statusText: String
    val statusColor: Color
    when {
        isWaiting -> {
            statusText = stringResource(R.string.status_waiting)
            statusColor = MaterialTheme.colorScheme.tertiary
        }
        isPending -> {
            statusText = stringResource(R.string.status_pending)
            statusColor = MaterialTheme.colorScheme.primary
        }
        else -> {
            statusText = "🟢 " + stringResource(R.string.status_online)
            statusColor = MaterialTheme.colorScheme.tertiary
        }
    }
    SwipeableDeviceCard(
        actions = {
            when {
                isWaiting -> {
                    SwipeActionButton(
                        icon = androidx.compose.material.icons.Icons.Default.Close,
                        label = stringResource(R.string.cancel),
                        onClick = onCancelClick
                    )
                }
                isPending -> {
                    // 操作按钮已移至主视图
                }
                else -> {
                    FilledTonalButton(
                        onClick = onPairClick,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.tv_action_connect),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column {
                DeviceInfoRow(
                    deviceName = node.name,
                    deviceId = node.deviceId,
                    ipPort = "${node.ip}:${node.port}",
                    statusText = statusText,
                    statusColor = statusColor
                )
                if (isPending) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onBlockClick, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                            Text(stringResource(R.string.action_block))
                        }
                        TextButton(onClick = onRejectClick, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                            Text(stringResource(R.string.action_reject))
                        }
                        Button(
                            onClick = onAcceptClick,
                            modifier = Modifier.padding(start = 8.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Text(stringResource(R.string.action_accept))
                        }
                    }
                }
            }
        }
    }
}

// ══════════════════════════════════════════════════════
// 黑名单设备卡片
// ══════════════════════════════════════════════════════

@Composable
fun BlockedDeviceCard(
    device: DeviceAuth,
    onUnblockClick: () -> Unit
) {
    SwipeableDeviceCard(
        actions = {
            SwipeActionButton(
                icon = Icons.Default.Delete,
                label = stringResource(R.string.action_unblock),
                onClick = onUnblockClick,
                contentColor = MaterialTheme.colorScheme.error
            )
        }
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            DeviceInfoRow(
                deviceName = device.deviceName,
                deviceId = device.deviceId,
                statusText = stringResource(R.string.tv_status_blocked),
                statusColor = MaterialTheme.colorScheme.error
            )
        }
    }
}

// ══════════════════════════════════════════════════════
// Previews
// ══════════════════════════════════════════════════════

@Preview(showBackground = true, name = "已配对设备卡片 - 在线")
@Composable
fun PairedDeviceCardOnlinePreview() {
    MaterialTheme {
        PairedDeviceCard(
            item = PairedDeviceItem(
                auth = DeviceAuth("abc12345", "Xiaomi Mi 11", "token123"),
                isOnline = true,
                node = DiscoveredNode("192.168.1.5", 8080, "Xiaomi Mi 11", "abc12345")
            ),
            isPending = false,
            isWaiting = false,
            onUnpairClick = {},
            onCancelClick = {},
            onAcceptClick = {},
            onRejectClick = {},
            onBlockClick = {}
        )
    }
}

@Preview(showBackground = true, name = "已配对设备卡片 - 离线")
@Composable
fun PairedDeviceCardOfflinePreview() {
    MaterialTheme {
        PairedDeviceCard(
            item = PairedDeviceItem(
                auth = DeviceAuth("def67890", "Samsung Tab S8", "token456"),
                isOnline = false,
                node = null
            ),
            isPending = false,
            isWaiting = false,
            onUnpairClick = {},
            onCancelClick = {},
            onAcceptClick = {},
            onRejectClick = {},
            onBlockClick = {}
        )
    }
}

@Preview(showBackground = true, name = "可用设备卡片")
@Composable
fun AvailableDeviceCardPreview() {
    MaterialTheme {
        AvailableDeviceCard(
            node = DiscoveredNode("192.168.1.10", 8080, "TV Box Pro", "ghi11223"),
            isPending = false,
            isWaiting = false,
            onPairClick = {},
            onCancelClick = {},
            onAcceptClick = {},
            onRejectClick = {},
            onBlockClick = {}
        )
    }
}

@Preview(showBackground = true, name = "可用设备卡片 - 等待中")
@Composable
fun AvailableDeviceCardWaitingPreview() {
    MaterialTheme {
        AvailableDeviceCard(
            node = DiscoveredNode("192.168.1.11", 8080, "Fire Stick", "jkl44556"),
            isPending = false,
            isWaiting = true,
            onPairClick = {},
            onCancelClick = {},
            onAcceptClick = {},
            onRejectClick = {},
            onBlockClick = {}
        )
    }
}

@Preview(showBackground = true, name = "可用设备卡片 - 收到配对请求")
@Composable
fun AvailableDeviceCardPendingPreview() {
    MaterialTheme {
        AvailableDeviceCard(
            node = DiscoveredNode("192.168.1.12", 8080, "New Phone", "mno77889"),
            isPending = true,
            isWaiting = false,
            onPairClick = {},
            onCancelClick = {},
            onAcceptClick = {},
            onRejectClick = {},
            onBlockClick = {}
        )
    }
}

@Preview(showBackground = true, name = "黑名单设备卡片")
@Composable
fun BlockedDeviceCardPreview() {
    MaterialTheme {
        BlockedDeviceCard(
            device = DeviceAuth("bad_device_id", "Untrusted Device", null, isBlocked = true),
            onUnblockClick = {}
        )
    }
}

@Preview(showBackground = true, name = "设备管理完整列表")
@Composable
fun DeviceManagerScreenPreview() {
    MaterialTheme {
        DeviceManagerContent(
            pairedDevices = listOf(
                PairedDeviceItem(
                    auth = DeviceAuth("abc12345", "Xiaomi Mi 11", "token123"),
                    isOnline = true,
                    node = DiscoveredNode("192.168.1.5", 8080, "Xiaomi Mi 11", "abc12345")
                ),
                PairedDeviceItem(
                    auth = DeviceAuth("def67890", "Samsung Tab", "token456"),
                    isOnline = false,
                    node = null
                )
            ),
            availableDevices = listOf(
                DiscoveredNode("192.168.1.10", 8080, "TV Box", "ghi11223")
            ),
            blockedDevices = listOf(
                DeviceAuth("bad_id", "BadDevice", null, isBlocked = true)
            ),
            pendingRequests = mapOf(
                "ghi11223" to DeviceInfo("ghi11223", "TV Box")
            ),
            sentRequests = emptySet(),
            onPairClick = {},
            onCancelClick = {},
            onAcceptClick = { _, _ -> },
            onRejectClick = { _, _ -> },
            onBlockClick = { _, _ -> },
            onUnpairClick = {},
            onUnblockClick = {},
            isRefreshing = false,
            onRefresh = {}
        )
    }
}
