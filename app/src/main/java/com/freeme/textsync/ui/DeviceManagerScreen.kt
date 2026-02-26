package com.freeme.textsync.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.freeme.textsync.R
import com.freeme.textsync.data.local.entity.DeviceAuth
import com.freeme.textsync.network.DiscoveredNode
import com.freeme.textsync.network.model.DeviceInfo
import com.freeme.textsync.ui.event.UiEvent

@Composable
fun DeviceManagerScreen(viewModel: DeviceManagerViewModel) {
    val authorizedDevices by viewModel.authorizedDevices.collectAsState()
    val blockedDevices by viewModel.blockedDevices.collectAsState()
    val discoveredNodes by viewModel.discoveredNodes.collectAsState()
    val pendingRequests by viewModel.pendingRequests.collectAsState()
    val sentRequests by viewModel.sentRequests.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }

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
            authorizedDevices = authorizedDevices,
            blockedDevices = blockedDevices,
            discoveredNodes = discoveredNodes,
            pendingRequests = pendingRequests,
            sentRequests = sentRequests,
            onConnectClick = { viewModel.requestConnection(it) },
            onCancelClick = { viewModel.cancelConnectionRequest(it) },
            onAcceptClick = { deviceId, name ->
                viewModel.handleConnectionRequest(deviceId, name, ConnectionAction.ALLOW)
            },
            onRejectClick = { deviceId, name ->
                viewModel.handleConnectionRequest(deviceId, name, ConnectionAction.REJECT)
            },
            onDisconnectClick = { viewModel.disconnectDevice(it) },
            onUnblockClick = { viewModel.unblockDevice(it) }
        )

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

@Composable
fun DeviceManagerContent(
    authorizedDevices: List<DeviceAuth>,
    blockedDevices: List<DeviceAuth>,
    discoveredNodes: Set<DiscoveredNode>,
    pendingRequests: Map<String, DeviceInfo>,
    sentRequests: Set<String>,
    onConnectClick: (DiscoveredNode) -> Unit,
    onCancelClick: (String) -> Unit,
    onAcceptClick: (String, String) -> Unit,
    onRejectClick: (String, String) -> Unit,
    onDisconnectClick: (String) -> Unit,
    onUnblockClick: (String) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        if (discoveredNodes.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.empty_device_list),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            // 已连接设备排在前面
            val sortedNodes =
                discoveredNodes.sortedByDescending { node ->
                    val isConnected =
                        authorizedDevices.any {
                            it.deviceId == node.name && it.token != null && !it.isBlocked
                        }
                    if (isConnected) 1 else 0
                }

            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(sortedNodes, key = { it.name }) { node ->
                    val deviceId = node.name
                    val isBlocked = blockedDevices.any { it.deviceId == deviceId }
                    val isConnected =
                        authorizedDevices.any {
                            it.deviceId == deviceId && it.token != null && !it.isBlocked
                        }
                    val isPending = pendingRequests.containsKey(deviceId)
                    val isWaiting = sentRequests.contains(deviceId)

                    DeviceCard(
                        node = node,
                        isConnected = isConnected,
                        isBlocked = isBlocked,
                        isPending = isPending,
                        isWaiting = isWaiting,
                        onConnectClick = { onConnectClick(node) },
                        onCancelClick = { onCancelClick(deviceId) },
                        onAcceptClick = { onAcceptClick(deviceId, node.name) },
                        onRejectClick = { onRejectClick(deviceId, node.name) },
                        onDisconnectClick = { onDisconnectClick(deviceId) },
                        onUnblockClick = { onUnblockClick(deviceId) }
                    )
                }
            }
        }
    }
}

@Composable
fun DeviceCard(
    node: DiscoveredNode,
        isConnected: Boolean,
        isBlocked: Boolean,
        isPending: Boolean,
        isWaiting: Boolean,
        onConnectClick: () -> Unit,
        onCancelClick: () -> Unit,
        onAcceptClick: () -> Unit,
        onRejectClick: () -> Unit,
        onDisconnectClick: () -> Unit,
        onUnblockClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "📱 ${node.name}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${node.ip}:${node.port}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                // 状态标签
                when {
                    isConnected ->
                        Text(
                                text = "✅ 已连接",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                            )
                    isBlocked ->
                        Text(
                                text = "🚫 已拉黑",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                            )
                    isWaiting ->
                        Text(
                                text = "⏳ 等待对方处理...",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary
                            )
                    isPending ->
                        Text(
                                text = "📩 对方请求连接",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                            )
                    else ->
                        Text(
                                text = "未连接",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                }
            }

            // 操作按钮
            when {
                isConnected -> {
                    TextButton(
                        onClick = onDisconnectClick,
                            colors =
                                ButtonDefaults.textButtonColors(
                                        contentColor = MaterialTheme.colorScheme.error
                                    )
                    ) { Text(stringResource(R.string.action_disconnect)) }
                }
                isBlocked -> {
                    TextButton(
                        onClick = onUnblockClick,
                            colors =
                                ButtonDefaults.textButtonColors(
                                        contentColor = MaterialTheme.colorScheme.primary
                                    )
                    ) { Text(stringResource(R.string.action_unblock)) }
                }
                isWaiting -> {
                    TextButton(
                        onClick = onCancelClick,
                            colors =
                                ButtonDefaults.textButtonColors(
                                        contentColor = MaterialTheme.colorScheme.error
                                    )
                    ) { Text("取消") }
                }
                isPending -> {
                    Row {
                        TextButton(
                            onClick = onRejectClick,
                                colors =
                                    ButtonDefaults.textButtonColors(
                                            contentColor = MaterialTheme.colorScheme.error
                                        )
                        ) { Text("拒绝") }
                        TextButton(
                            onClick = onAcceptClick,
                                colors =
                                    ButtonDefaults.textButtonColors(
                                            contentColor = MaterialTheme.colorScheme.primary
                                        )
                        ) { Text("接收") }
                    }
                }
                else -> {
                    TextButton(
                        onClick = onConnectClick,
                            colors =
                                ButtonDefaults.textButtonColors(
                                        contentColor = MaterialTheme.colorScheme.primary
                                    )
                    ) { Text("连接") }
                }
            }
        }
    }
}

@androidx.compose.ui.tooling.preview.Preview(showBackground = true, name = "Device Manager Preview")
@Composable
fun DeviceManagerScreenPreview() {
    MaterialTheme {
        DeviceManagerContent(
            authorizedDevices = emptyList(),
            blockedDevices = emptyList(),
            discoveredNodes = setOf(
                DiscoveredNode("192.168.1.5", 8080, "Phone 1"),
                DiscoveredNode("192.168.1.10", 8080, "TV Box")
            ),
            pendingRequests = mapOf("Phone 1" to DeviceInfo("Phone 1", "User")),
            sentRequests = setOf("TV Box"),
            onConnectClick = {},
            onCancelClick = {},
            onAcceptClick = { _, _ -> },
            onRejectClick = { _, _ -> },
            onDisconnectClick = {},
            onUnblockClick = {}
        )
    }
}
