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
import com.freeme.textsync.data.local.entity.DeviceAuth

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceManagerScreen(viewModel: DeviceManagerViewModel, onNavigateBack: () -> Unit) {
    val authorizedDevices by viewModel.authorizedDevices.collectAsState()
    val blockedDevices by viewModel.blockedDevices.collectAsState()
    var selectedTabIndex by remember { mutableStateOf(0) }
    val tabs =
            listOf(stringResource(R.string.tab_whitelist), stringResource(R.string.tab_blocklist))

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
            TabRow(selectedTabIndex = selectedTabIndex) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                            selected = selectedTabIndex == index,
                            onClick = { selectedTabIndex = index },
                            text = { Text(title) }
                    )
                }
            }

            Box(modifier = Modifier.fillMaxSize()) {
                if (selectedTabIndex == 0) {
                    DeviceList(
                            devices = authorizedDevices,
                            actionText = stringResource(R.string.action_disconnect),
                            onActionClick = { viewModel.disconnectDevice(it) }
                    )
                } else {
                    DeviceList(
                            devices = blockedDevices,
                            actionText = stringResource(R.string.action_unblock),
                            onActionClick = { viewModel.unblockDevice(it) }
                    )
                }
            }
        }
    }
}

@Composable
fun DeviceList(devices: List<DeviceAuth>, actionText: String, onActionClick: (DeviceAuth) -> Unit) {
    if (devices.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                    stringResource(R.string.empty_device_list),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    } else {
        LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(devices, key = { it.deviceId }) { device ->
                DeviceCard(
                        device = device,
                        actionText = actionText,
                        onActionClick = { onActionClick(device) }
                )
            }
        }
    }
}

@Composable
fun DeviceCard(device: DeviceAuth, actionText: String, onActionClick: () -> Unit) {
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
                        text = device.deviceName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                )
                Text(
                        text = device.deviceId,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(
                    onClick = onActionClick,
                    colors =
                            ButtonDefaults.textButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error
                            )
            ) { Text(actionText) }
        }
    }
}
