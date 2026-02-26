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
    val authorizedDevices by viewModel.authorizedDevices.collectAsState()
    val blockedDevices by viewModel.blockedDevices.collectAsState()
    val discoveredNodes by viewModel.discoveredNodes.collectAsState()
    val pendingRequests by viewModel.pendingRequests.collectAsState()
    val sentRequests by viewModel.sentRequests.collectAsState()

    TvDeviceManagerContent(
        authorizedDevices = authorizedDevices,
        blockedDevices = blockedDevices,
        discoveredNodes = discoveredNodes,
        pendingRequests = pendingRequests,
        sentRequests = sentRequests,
        onConnect = { viewModel.requestConnection(it) },
        onCancel = { viewModel.cancelConnectionRequest(it) },
        onAccept = { id, name -> viewModel.handleConnectionRequest(id, name, ConnectionAction.ALLOW) },
        onReject = { id, name -> viewModel.handleConnectionRequest(id, name, ConnectionAction.REJECT) },
        onDisconnect = { viewModel.disconnectDevice(it) },
        onUnblock = { viewModel.unblockDevice(it) }
    )
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvDeviceManagerContent(
    authorizedDevices: List<DeviceAuth>,
    blockedDevices: List<DeviceAuth>,
    discoveredNodes: Set<DiscoveredNode>,
    pendingRequests: Map<String, DeviceInfo>,
    sentRequests: Set<String>,
    onConnect: (DiscoveredNode) -> Unit,
    onCancel: (String) -> Unit,
    onAccept: (String, String) -> Unit,
    onReject: (String, String) -> Unit,
    onDisconnect: (String) -> Unit,
    onUnblock: (String) -> Unit
) {
    var showActionMenuForNode by remember { mutableStateOf<DiscoveredNode?>(null) }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
            if (discoveredNodes.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.empty_device_list),
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            } else {
                val sortedNodes = discoveredNodes.sortedByDescending { node ->
                    val isConnected = authorizedDevices.any { it.deviceId == node.name && it.token != null && !it.isBlocked }
                    if (isConnected) 1 else 0
                }

                LazyColumn(
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(sortedNodes, key = { it.name }) { node ->
                        val deviceId = node.name
                        val isBlocked = blockedDevices.any { it.deviceId == deviceId }
                        val isConnected = authorizedDevices.any { it.deviceId == deviceId && it.token != null && !it.isBlocked }
                        val isPending = pendingRequests.containsKey(deviceId)
                        val isWaiting = sentRequests.contains(deviceId)

                        TvDeviceCard(
                            node = node,
                            isConnected = isConnected,
                            isBlocked = isBlocked,
                            isPending = isPending,
                            isWaiting = isWaiting,
                            onClick = { showActionMenuForNode = node }
                        )
                    }
                }
            }
        }
    }

    showActionMenuForNode?.let { node ->
        val deviceId = node.name
        val isBlocked = blockedDevices.any { it.deviceId == deviceId }
        val isConnected = authorizedDevices.any { it.deviceId == deviceId && it.token != null && !it.isBlocked }
        val isPending = pendingRequests.containsKey(deviceId)
        val isWaiting = sentRequests.contains(deviceId)

        TvDeviceActionMenu(
            node = node,
            isConnected = isConnected,
            isBlocked = isBlocked,
            isPending = isPending,
            isWaiting = isWaiting,
            onConnect = { onConnect(node) },
            onCancel = { onCancel(deviceId) },
            onAccept = { onAccept(deviceId, node.name) },
            onReject = { onReject(deviceId, node.name) },
            onDisconnect = { onDisconnect(deviceId) },
            onUnblock = { onUnblock(deviceId) },
            onDismiss = { showActionMenuForNode = null }
        )
    }
}

@Composable
fun TvDeviceCard(
    node: DiscoveredNode,
    isConnected: Boolean,
    isBlocked: Boolean,
    isPending: Boolean,
    isWaiting: Boolean,
    onClick: () -> Unit
) {
    // 焦点态放大动画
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
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "📱 ${node.name}",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${node.ip}:${node.port}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // 状态标签
            val statusText = when {
                isConnected -> stringResource(R.string.tv_status_connected)
                isBlocked -> stringResource(R.string.tv_status_blocked)
                isWaiting -> stringResource(R.string.tv_status_waiting)
                isPending -> stringResource(R.string.tv_status_pending)
                else -> stringResource(R.string.tv_status_disconnected)
            }
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelLarge,
                color = if (isConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvDeviceActionMenu(
    node: DiscoveredNode,
    isConnected: Boolean,
    isBlocked: Boolean,
    isPending: Boolean,
    isWaiting: Boolean,
    onConnect: () -> Unit,
    onCancel: () -> Unit,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    onDisconnect: () -> Unit,
    onUnblock: () -> Unit,
    onDismiss: () -> Unit
) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { androidx.compose.material3.Text(stringResource(R.string.tv_device_action_title, node.name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    isConnected -> {
                        Button(onClick = { onDisconnect(); onDismiss() }, modifier = Modifier.fillMaxWidth()) {
                            androidx.compose.material3.Text(stringResource(R.string.tv_action_disconnect))
                        }
                    }
                    isBlocked -> {
                        Button(onClick = { onUnblock(); onDismiss() }, modifier = Modifier.fillMaxWidth()) {
                            androidx.compose.material3.Text(stringResource(R.string.tv_action_unblock))
                        }
                    }
                    isWaiting -> {
                        Button(onClick = { onCancel(); onDismiss() }, modifier = Modifier.fillMaxWidth()) {
                            androidx.compose.material3.Text(stringResource(R.string.tv_action_cancel_request))
                        }
                    }
                    isPending -> {
                        Button(onClick = { onAccept(); onDismiss() }, modifier = Modifier.fillMaxWidth()) {
                            androidx.compose.material3.Text(stringResource(R.string.tv_action_accept_request))
                        }
                        Button(onClick = { onReject(); onDismiss() }, modifier = Modifier.fillMaxWidth()) {
                            androidx.compose.material3.Text(stringResource(R.string.tv_action_reject_request))
                        }
                    }
                    else -> {
                        Button(onClick = { onConnect(); onDismiss() }, modifier = Modifier.fillMaxWidth()) {
                            androidx.compose.material3.Text(stringResource(R.string.tv_action_connect))
                        }
                    }
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) {
                androidx.compose.material3.Text(stringResource(R.string.tv_action_close))
            }
        }
    )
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
            authorizedDevices = emptyList(),
            blockedDevices = emptyList(),
            discoveredNodes = setOf(
                DiscoveredNode("192.168.1.50", 8080, "Smart TV"),
                DiscoveredNode("192.168.1.51", 8080, "Living Room Box")
            ),
            pendingRequests = emptyMap(),
            sentRequests = setOf("Smart TV"),
            onConnect = {},
            onCancel = {},
            onAccept = { _, _ -> },
            onReject = { _, _ -> },
            onDisconnect = {},
            onUnblock = {}
        )
    }
}
