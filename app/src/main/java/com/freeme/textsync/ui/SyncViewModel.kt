package com.freeme.textsync.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.freeme.textsync.data.local.entity.SyncItem
import com.freeme.textsync.network.DiscoveredNode
import com.freeme.textsync.network.KtorSyncClient
import com.freeme.textsync.network.KtorSyncServer
import com.freeme.textsync.network.NetworkConnectivityObserver
import com.freeme.textsync.network.NsdDiscoveryManager
import com.freeme.textsync.repository.SyncRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class SyncViewModel
@Inject
constructor(
        private val syncRepository: SyncRepository,
        private val nsdDiscoveryManager: NsdDiscoveryManager,
        private val ktorSyncServer: KtorSyncServer,
        private val ktorSyncClient: KtorSyncClient,
        private val connectivityObserver: NetworkConnectivityObserver
) : ViewModel() {

    // 暴露核心状态流至 Compose UI
    val activeItems: StateFlow<List<SyncItem>> =
            syncRepository.activeItems.stateIn(
                    viewModelScope,
                    SharingStarted.WhileSubscribed(5000),
                    emptyList()
            )

    // 只暴露白名单中且在线的节点给 UI
    val discoveredNodes: StateFlow<Set<DiscoveredNode>> =
            combine(nsdDiscoveryManager.discoveredNodes, syncRepository.authorizedDevices) {
                            nodes,
                            authorized ->
                        val authorizedIds = authorized.map { it.deviceId }.toSet()
                        nodes.filter { "${it.ip}:${it.port}" in authorizedIds }.toSet()
                    }
                    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val boundPort: StateFlow<Int?> = ktorSyncServer.boundPort

    val isNetworkAvailable: StateFlow<Boolean> = connectivityObserver.isConnected

    val pendingRequests = syncRepository.pendingRequestFlow

    init {
        startAllServices()
        observeNetworkChanges()
    }

    /** 处理设备的连接请求操作结果 */
    fun handleConnectionRequest(deviceId: String, deviceName: String, action: ConnectionAction) {
        viewModelScope.launch {
            when (action) {
                ConnectionAction.ALLOW -> {
                    // 生成一串简单的 token
                    val token = java.util.UUID.randomUUID().toString()
                    syncRepository.saveOrUpdateDeviceAuth(
                            com.freeme.textsync.data.local.entity.DeviceAuth(
                                    deviceId = deviceId,
                                    deviceName = deviceName,
                                    token = token,
                                    isBlocked = false
                            )
                    )
                }
                ConnectionAction.REJECT -> {
                    // 仅移除队列，不做持久化，下一次还会弹窗
                    syncRepository.removePendingRequest(deviceId)
                }
                ConnectionAction.BLOCK -> {
                    // 加入黑名单
                    syncRepository.saveOrUpdateDeviceAuth(
                            com.freeme.textsync.data.local.entity.DeviceAuth(
                                    deviceId = deviceId,
                                    deviceName = deviceName,
                                    token = null,
                                    isBlocked = true
                            )
                    )
                }
            }
        }
    }
    /** 启动全部网络相关服务。 */
    private fun startAllServices() {
        connectivityObserver.startObserving()
        ktorSyncServer.startServer()
        nsdDiscoveryManager.startDiscovery()
        ktorSyncClient.startListening()
    }

    /**
     * 监听网络连接状态变化：
     * - WiFi 断开时：停止 NSD 发现与注册，避免无意义的网络 IO
     * - WiFi 恢复时：自动重启 Server + NSD，使得设备在短暂离线后能被重新发现
     */
    private fun observeNetworkChanges() {
        viewModelScope.launch {
            var wasConnected = connectivityObserver.isConnected.value

            connectivityObserver.isConnected.collectLatest { isConnected ->
                if (isConnected && !wasConnected) {
                    // 网络恢复 → 重启服务
                    Log.d("SyncViewModel", "Wi-Fi 已恢复，正在重启同步服务...")
                    restartSyncServices()
                } else if (!isConnected && wasConnected) {
                    // 网络断开 → 清理旧节点避免推送至失效地址
                    Log.w("SyncViewModel", "Wi-Fi 已断开，暂停发现服务...")
                    nsdDiscoveryManager.stopDiscovery()
                    nsdDiscoveryManager.stopRegistration()
                }
                wasConnected = isConnected
            }
        }
    }

    /** 重启同步服务（用于网络恢复后的自动恢复）。 */
    private fun restartSyncServices() {
        // 先停旧的
        ktorSyncServer.stopServer()
        nsdDiscoveryManager.stopDiscovery()

        // 再起新的
        ktorSyncServer.startServer()
        nsdDiscoveryManager.startDiscovery()
    }

    // ========== UI 操作入口 ==========

    fun addItem(content: String) {
        if (content.isBlank()) return
        viewModelScope.launch {
            val item = SyncItem(content = content)
            syncRepository.saveOrUpdateItemLocal(item)
        }
    }

    fun updateItem(id: String, newContent: String) {
        if (newContent.isBlank()) return
        viewModelScope.launch {
            val item = SyncItem(id = id, content = newContent)
            syncRepository.saveOrUpdateItemLocal(item)
        }
    }

    fun deleteItem(id: String) {
        viewModelScope.launch { syncRepository.deleteItemLocal(id) }
    }

    /** 手动同步单条数据：重新广播到所有发现的节点 */
    fun syncItem(id: String) {
        viewModelScope.launch {
            val item = syncRepository.getItemById(id)
            if (item != null) {
                syncRepository.saveOrUpdateItemLocal(
                        item.copy(updatedAt = System.currentTimeMillis())
                )
                Log.d("SyncViewModel", "手动同步: ${item.id}")
            }
        }
    }

    /** 手动上线广播：重新注册 NSD 服务告知局域网上线 */
    fun broadcastOnline() {
        restartSyncServices()
        Log.d("SyncViewModel", "手动上线广播已发送")
    }

    /** 同步所有内容：遍历当前列表逐一重新广播 */
    fun syncAllItems() {
        viewModelScope.launch {
            val items = activeItems.value
            val now = System.currentTimeMillis()
            items.forEach { item ->
                syncRepository.saveOrUpdateItemLocal(item.copy(updatedAt = now))
            }
            Log.d("SyncViewModel", "批量同步完成，共 ${items.size} 条")
        }
    }

    override fun onCleared() {
        super.onCleared()
        connectivityObserver.stopObserving()
        ktorSyncServer.stopServer()
        nsdDiscoveryManager.stopDiscovery()
        nsdDiscoveryManager.stopRegistration()
    }
}
