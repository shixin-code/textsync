package com.freeme.textsync

import android.app.UiModeManager
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.freeme.textsync.ui.ConnectionAction
import com.freeme.textsync.ui.DeviceManagerScreen
import com.freeme.textsync.ui.DeviceManagerViewModel
import com.freeme.textsync.ui.MobileSyncScreen
import com.freeme.textsync.ui.SyncViewModel
import com.freeme.textsync.ui.TvSyncScreen
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    private val viewModel: SyncViewModel by viewModels()
    private val deviceManagerViewModel: DeviceManagerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val uiModeManager = getSystemService(UI_MODE_SERVICE) as UiModeManager
        val isTv = uiModeManager.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION

        setContent {
            MaterialTheme {
                val pendingRequest by viewModel.pendingRequests.collectAsState(initial = null)
                var showDeviceManager by remember { mutableStateOf(false) }

                Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                ) {
                    if (showDeviceManager) {
                        DeviceManagerScreen(
                                viewModel = deviceManagerViewModel,
                                onNavigateBack = { showDeviceManager = false }
                        )
                    } else {
                        if (isTv) {
                            TvSyncScreen(viewModel = viewModel)
                        } else {
                            MobileSyncScreen(
                                    viewModel = viewModel,
                                    onNavigateToDeviceManager = { showDeviceManager = true }
                            )
                        }
                    }

                    // 连接请求弹窗（全局，不受页面切换影响）
                    pendingRequest?.let { request ->
                        androidx.compose.material3.AlertDialog(
                                onDismissRequest = {
                                    viewModel.handleConnectionRequest(
                                            request.deviceId,
                                            request.deviceName,
                                            ConnectionAction.REJECT
                                    )
                                },
                                title = { androidx.compose.material3.Text("连接请求") },
                                text = {
                                    androidx.compose.material3.Text(
                                            "设备 [${request.deviceName}] 正在请求连接。是否允许？"
                                    )
                                },
                                confirmButton = {
                                    androidx.compose.material3.TextButton(
                                            onClick = {
                                                viewModel.handleConnectionRequest(
                                                        request.deviceId,
                                                        request.deviceName,
                                                        ConnectionAction.ALLOW
                                                )
                                            }
                                    ) {
                                        androidx.compose.material3.Text(
                                                "允许",
                                                color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                },
                                dismissButton = {
                                    androidx.compose.foundation.layout.Row {
                                        androidx.compose.material3.TextButton(
                                                onClick = {
                                                    viewModel.handleConnectionRequest(
                                                            request.deviceId,
                                                            request.deviceName,
                                                            ConnectionAction.BLOCK
                                                    )
                                                }
                                        ) {
                                            androidx.compose.material3.Text(
                                                    "拒绝并拉黑",
                                                    color = MaterialTheme.colorScheme.error
                                            )
                                        }
                                        androidx.compose.material3.TextButton(
                                                onClick = {
                                                    viewModel.handleConnectionRequest(
                                                            request.deviceId,
                                                            request.deviceName,
                                                            ConnectionAction.REJECT
                                                    )
                                                }
                                        ) { androidx.compose.material3.Text("拒绝") }
                                    }
                                }
                        )
                    }
                }
            }
        }
    }
}
