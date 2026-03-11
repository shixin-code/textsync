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
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    val serviceRegisteredEvent = nsdDiscoveryManager.serviceRegisteredEvent

    private val _syncCompletedEvent = kotlinx.coroutines.flow.MutableSharedFlow<Unit>()
    val syncCompletedEvent = _syncCompletedEvent.asSharedFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    // 确保重启网络服务是一个原子操作，防止因疯狂点击引起的空指针或端口占用竞态问题
    private val restartMutex = Mutex()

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
                        nodes.filter { it.deviceId in authorizedIds }.toSet()
                    }
                    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val boundPort: StateFlow<Int?> = ktorSyncServer.boundPort

    val isNetworkAvailable: StateFlow<Boolean> = connectivityObserver.isConnected

    val localIp: StateFlow<String?> = connectivityObserver.localIp

    init {
        startAllServices()
        observeNetworkChanges()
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
                    nsdDiscoveryManager.clearDiscoveredNodes()
                }
                wasConnected = isConnected
            }
        }
    }

    /** 重启同步服务（异步执行，互斥锁保护，避免并发时停旧/起新的冲撞）。 */
    private suspend fun restartSyncServices() = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        restartMutex.withLock {
            // 先停旧的
            ktorSyncServer.stopServer()
            nsdDiscoveryManager.stopDiscovery()

            // 再起新的
            ktorSyncServer.startServer()
            nsdDiscoveryManager.startDiscovery()
        }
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
        viewModelScope.launch {
            restartSyncServices()
            Log.d("SyncViewModel", "手动上线广播已异步发送")
        }
    }

    /** 同步所有内容：遍历当前列表逐一重新广播 */
    fun syncAllItems() {
        viewModelScope.launch {
            _isRefreshing.value = true
            val items = activeItems.value
            val now = System.currentTimeMillis()

            val itemsToUpdate = items.map { it.copy(updatedAt = now) }
            syncRepository.saveOrUpdateItemsLocal(itemsToUpdate)
            // 由于本地更新数据库操作过快，若不挂起，Compose 无法捕捉到 isRefreshing = true
            // 的过程，从而错过 LaunchedEffect 触发关闭圈圈动画的时机。加入视觉过渡。
            delay(400)

            // 触发通知给 MainActivity 弹 Toast（因为此时所有存储操作已派发入网）
            _syncCompletedEvent.emit(Unit)
        }
    }

    /**
     * 停止刷新状态（供外部接收到事件时主动调用）
     */
    fun finishRefreshing() {
        _isRefreshing.value = false
    }

    override fun onCleared() {
        super.onCleared()
        connectivityObserver.stopObserving()
        ktorSyncServer.stopServer()
        nsdDiscoveryManager.stopDiscovery()
        nsdDiscoveryManager.stopRegistration()
    }
}
