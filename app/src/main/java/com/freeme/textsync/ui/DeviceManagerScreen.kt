package com.freeme.textsync.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.freeme.textsync.R
import com.freeme.textsync.network.DiscoveredNode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceManagerScreen(viewModel: DeviceManagerViewModel, onNavigateBack: () -> Unit) {
    val authorizedDevices by viewModel.authorizedDevices.collectAsState()
    val blockedDevices by viewModel.blockedDevices.collectAsState()
    val discoveredNodes by viewModel.discoveredNodes.collectAsState()

    var showConnectDialog by remember { mutableStateOf<DiscoveredNode?>(null) }

    Scaffold(
            topBar = {
                TopAppBar(
                        title = { Text(stringResource(R.string.title_device_manager)) },
                        navigationIcon = {
                            IconButton(onClick = onNavigateBack) {
                                Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                            }
                        },
                        colors =
                                TopAppBarDefaults.topAppBarColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        titleContentColor = MaterialTheme.colorScheme.primary
                                )
                )
            }
    ) { paddingValues ->
        Column(modifier = Modifier.fillMaxSize().padding(paddingValues)) {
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
                                        it.deviceId == "${node.ip}:${node.port}" &&
                                                it.token != null &&
                                                !it.isBlocked
                                    }
                            if (isConnected) 1 else 0
                        }

                LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                ) {
                    items(sortedNodes, key = { "${it.ip}:${it.port}" }) { node ->
                        val deviceId = "${node.ip}:${node.port}"
                        val isBlocked = blockedDevices.any { it.deviceId == deviceId }
                        val isConnected =
                                authorizedDevices.any {
                                    it.deviceId == deviceId && it.token != null && !it.isBlocked
                                }

                        DeviceCard(
                                node = node,
                                isConnected = isConnected,
                                isBlocked = isBlocked,
                                onConnectClick = { showConnectDialog = node },
                                onDisconnectClick = { viewModel.disconnectDevice(deviceId) },
                                onUnblockClick = { viewModel.unblockDevice(deviceId) }
                        )
                    }
                }
            }
        }
    }

    if (showConnectDialog != null) {
        AlertDialog(
                onDismissRequest = { showConnectDialog = null },
                title = { Text("确认连接") },
                text = { Text("是否向设备 [${showConnectDialog?.name}] 发送连接请求？\n只有互相连接的设备才会同步数据。") },
                confirmButton = {
                    TextButton(
                            onClick = {
                                viewModel.requestConnection(showConnectDialog!!)
                                showConnectDialog = null
                            }
                    ) { Text("发送请求") }
                },
                dismissButton = {
                    TextButton(onClick = { showConnectDialog = null }) { Text("取消") }
                }
        )
    }
}

@Composable
fun DeviceCard(
        node: DiscoveredNode,
        isConnected: Boolean,
        isBlocked: Boolean,
        onConnectClick: () -> Unit,
        onDisconnectClick: () -> Unit,
        onUnblockClick: () -> Unit
) {
    Card(
            modifier =
                    Modifier.fillMaxWidth()
                            .then(
                                    if (!isConnected && !isBlocked) {
                                        Modifier.clickable { onConnectClick() }
                                    } else {
                                        Modifier
                                    }
                            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                        text = node.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                )
                Text(
                        text = "${node.ip}:${node.port}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (isConnected) {
                    Text(
                            text = "已连接",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                    )
                } else if (isBlocked) {
                    Text(
                            text = "已拉黑",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                    )
                } else {
                    Text(
                            text = "未连接 (点击连接)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (isConnected) {
                TextButton(
                        onClick = onDisconnectClick,
                        colors =
                                ButtonDefaults.textButtonColors(
                                        contentColor = MaterialTheme.colorScheme.error
                                )
                ) { Text(stringResource(R.string.action_disconnect)) }
            } else if (isBlocked) {
                TextButton(
                        onClick = onUnblockClick,
                        colors =
                                ButtonDefaults.textButtonColors(
                                        contentColor = MaterialTheme.colorScheme.primary
                                )
                ) { Text(stringResource(R.string.action_unblock)) }
            } else {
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
