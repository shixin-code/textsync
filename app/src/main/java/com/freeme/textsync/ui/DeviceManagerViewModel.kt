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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch

/**
 * 已配对设备的展示数据，包含在线状态和对应的网络节点信息。
 */
data class PairedDeviceItem(
    val auth: DeviceAuth,
    val isOnline: Boolean,
    val node: DiscoveredNode?
)

@HiltViewModel
class DeviceManagerViewModel
@Inject
constructor(
    private val syncRepository: SyncRepository,
    private val nsdDiscoveryManager: NsdDiscoveryManager,
    private val connectionRepository: ConnectionRepository
) : ViewModel() {
    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    /** 一次性 UI 事件（Snackbar 提示等） */
    val uiEvents: SharedFlow<UiEvent> = connectionRepository.uiEvents

    val discoveredNodes: StateFlow<Set<DiscoveredNode>> =
        nsdDiscoveryManager.discoveredNodes.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptySet()
        )

    val blockedDevices: StateFlow<List<DeviceAuth>> =
        syncRepository.blockedDevices.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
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

    /** 已保存分段：已配对设备（无论在线与否），附带在线状态 */
    val pairedDevices: StateFlow<List<PairedDeviceItem>> =
        combine(
            syncRepository.authorizedDevices,
            nsdDiscoveryManager.discoveredNodes
        ) { authDevices, nodes ->
            authDevices.map { auth ->
                val matchedNode = nodes.find { it.deviceId == auth.deviceId }
                PairedDeviceItem(
                    auth = auth,
                    isOnline = matchedNode != null,
                    node = matchedNode
                )
            }.sortedByDescending { it.isOnline } // 在线设备排前面
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    /** 可用设备分段：在线但未配对且未拉黑的设备 */
    val availableDevices: StateFlow<List<DiscoveredNode>> =
        combine(
            nsdDiscoveryManager.discoveredNodes,
            syncRepository.authorizedDevices,
            syncRepository.blockedDevices
        ) { nodes, authDevices, blocked ->
            val pairedIds = authDevices.map { it.deviceId }.toSet()
            val blockedIds = blocked.map { it.deviceId }.toSet()
            nodes.filter { it.deviceId !in pairedIds && it.deviceId !in blockedIds }
                .sortedBy { it.name }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )
    /**
     * 更新刷新状态（真正的网络操作已交由 onBroadcastOnline 处理）
     * 界面刷新开启，关闭由外部监听异步事件调用 finishRefreshing
     */
    fun refresh() {
        _isRefreshing.value = true
    }

    /**
     * 更新刷新状态为完毕
     */
    fun finishRefreshing() {
        _isRefreshing.value = false
    }

    /** 发起配对请求 */
    fun requestPairing(node: DiscoveredNode) {
        viewModelScope.launch { connectionRepository.requestPairing(node) }
    }

    /** 取消已发送的配对请求 */
    fun cancelConnectionRequest(deviceId: String) {
        viewModelScope.launch { connectionRepository.cancelConnectionRequest(deviceId) }
    }

    /** 取消配对（同时通知对方） */
    fun unpairDevice(deviceId: String) {
        viewModelScope.launch { connectionRepository.unpairDevice(deviceId) }
    }

    fun unblockDevice(deviceId: String) {
        viewModelScope.launch { connectionRepository.unblockDevice(deviceId) }
    }

    /** 处理收到的配对请求 */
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
