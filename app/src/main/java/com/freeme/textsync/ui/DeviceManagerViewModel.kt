package com.freeme.textsync.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.freeme.textsync.data.local.entity.DeviceAuth
import com.freeme.textsync.network.DiscoveredNode
import com.freeme.textsync.network.KtorSyncClient
import com.freeme.textsync.network.NsdDiscoveryManager
import com.freeme.textsync.network.model.DeviceInfo
import com.freeme.textsync.repository.SyncRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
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
        private val ktorSyncClient: KtorSyncClient
) : ViewModel() {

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
                viewModelScope.launch { ktorSyncClient.requestConnection(node) }
        }

        /** 取消已发送的连接请求 */
        fun cancelConnectionRequest(deviceId: String) {
                viewModelScope.launch { ktorSyncClient.cancelConnectionRequest(deviceId) }
        }

        /** 断开连接（同时通知对方） */
        fun disconnectDevice(deviceId: String) {
                viewModelScope.launch {
                        syncRepository.deleteDeviceAuth(deviceId)
                        ktorSyncClient.notifyDisconnect(deviceId)
                }
        }

        fun unblockDevice(deviceId: String) {
                viewModelScope.launch { syncRepository.deleteDeviceAuth(deviceId) }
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
                                        val token = java.util.UUID.randomUUID().toString()
                                        val auth =
                                                DeviceAuth(
                                                        deviceId = deviceId,
                                                        deviceName = deviceName,
                                                        token = token,
                                                        isBlocked = false
                                                )
                                        syncRepository.saveOrUpdateDeviceAuth(auth)
                                        ktorSyncClient.notifyConnectionAccepted(deviceId, token)
                                }
                                ConnectionAction.REJECT -> {
                                        syncRepository.removePendingRequest(deviceId)
                                        ktorSyncClient.notifyConnectionRejected(deviceId)
                                }
                                ConnectionAction.BLOCK -> {
                                        val auth =
                                                DeviceAuth(
                                                        deviceId = deviceId,
                                                        deviceName = deviceName,
                                                        token = null,
                                                        isBlocked = true
                                                )
                                        syncRepository.saveOrUpdateDeviceAuth(auth)
                                }
                        }
                }
        }
}
