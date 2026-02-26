package com.freeme.textsync.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.freeme.textsync.data.local.entity.DeviceAuth
import com.freeme.textsync.network.DiscoveredNode
import com.freeme.textsync.network.NsdDiscoveryManager
import com.freeme.textsync.network.model.DeviceInfo
import com.freeme.textsync.repository.ConnectionRepository
import com.freeme.textsync.repository.SyncRepository
import com.freeme.textsync.ui.event.UiEvent
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class DeviceManagerViewModel
@Inject
constructor(
    private val syncRepository: SyncRepository,
        private val nsdDiscoveryManager: NsdDiscoveryManager,
        private val connectionRepository: ConnectionRepository
) : ViewModel() {

    /** 一次性 UI 事件（Snackbar 提示等） */
    val uiEvents: SharedFlow<UiEvent> = connectionRepository.uiEvents

    val authorizedDevices: StateFlow<List<DeviceAuth>> =
            syncRepository.authorizedDevices.stateIn(
                    scope = viewModelScope,
                        started = SharingStarted.WhileSubscribed(5000),
                        initialValue = emptyList()
                )

        val blockedDevices: StateFlow<List<DeviceAuth>> =
            syncRepository.blockedDevices.stateIn(
                    scope = viewModelScope,
                        started = SharingStarted.WhileSubscribed(5000),
                        initialValue = emptyList()
                )

        val discoveredNodes: StateFlow<Set<DiscoveredNode>> =
            nsdDiscoveryManager.discoveredNodes.stateIn(
                    scope = viewModelScope,
                        started = SharingStarted.WhileSubscribed(5000),
                        initialValue = emptySet()
                )

        val pendingRequests: StateFlow<Map<String, DeviceInfo>> =
            syncRepository.pendingRequestsFlow.stateIn(
                    scope = viewModelScope,
                        started = SharingStarted.WhileSubscribed(5000),
                        initialValue = emptyMap()
                )

        val sentRequests: StateFlow<Set<String>> =
            syncRepository.sentRequestsFlow.stateIn(
                    scope = viewModelScope,
                        started = SharingStarted.WhileSubscribed(5000),
                        initialValue = emptySet()
                )

        /** 发起连接请求 */
        fun requestConnection(node: DiscoveredNode) {
            viewModelScope.launch { connectionRepository.requestConnection(node) }
        }

        /** 取消已发送的连接请求 */
        fun cancelConnectionRequest(deviceId: String) {
            viewModelScope.launch { connectionRepository.cancelConnectionRequest(deviceId) }
        }

        /** 断开连接（同时通知对方） */
        fun disconnectDevice(deviceId: String) {
            viewModelScope.launch { connectionRepository.disconnectDevice(deviceId) }
        }

        fun unblockDevice(deviceId: String) {
            viewModelScope.launch { connectionRepository.unblockDevice(deviceId) }
        }

        /** 处理收到的连接请求 */
        fun handleConnectionRequest(
            deviceId: String,
                deviceName: String,
                action: ConnectionAction
        ) {
            viewModelScope.launch {
                    when (action) {
                            ConnectionAction.ALLOW -> {
                                connectionRepository.acceptConnection(deviceId, deviceName)
                            }
                            ConnectionAction.REJECT -> {
                                connectionRepository.rejectConnection(deviceId)
                            }
                            ConnectionAction.BLOCK -> {
                                connectionRepository.blockDevice(deviceId, deviceName)
                            }
                    }
                }
        }
}
