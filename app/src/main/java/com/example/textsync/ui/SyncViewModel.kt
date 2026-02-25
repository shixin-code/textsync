package com.example.textsync.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.textsync.data.local.entity.SyncItem
import com.example.textsync.network.DiscoveredNode
import com.example.textsync.network.KtorSyncClient
import com.example.textsync.network.KtorSyncServer
import com.example.textsync.network.NsdDiscoveryManager
import com.example.textsync.repository.SyncRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class SyncViewModel
@Inject
constructor(
        private val syncRepository: SyncRepository,
        private val nsdDiscoveryManager: NsdDiscoveryManager,
        private val ktorSyncServer: KtorSyncServer,
        private val ktorSyncClient: KtorSyncClient
) : ViewModel() {

    // 暴露核心状态流至 Compose UI
    val activeItems: StateFlow<List<SyncItem>> =
            syncRepository.activeItems.stateIn(
                    viewModelScope,
                    SharingStarted.WhileSubscribed(5000),
                    emptyList()
            )

    val discoveredNodes: StateFlow<Set<DiscoveredNode>> = nsdDiscoveryManager.discoveredNodes

    val boundPort: StateFlow<Int?> = ktorSyncServer.boundPort

    init {
        // App 启动时，开启同步端
        ktorSyncServer.startServer()
        // App 启动时，开启服务发现
        nsdDiscoveryManager.startDiscovery()
        // 开启监听推送机制
        ktorSyncClient.startListening()
    }

    // 新增记录
    fun addItem(content: String) {
        if (content.isBlank()) return
        viewModelScope.launch {
            val item = SyncItem(content = content)
            syncRepository.saveOrUpdateItemLocal(item)
        }
    }

    // 修改记录
    fun updateItem(id: String, newContent: String) {
        if (newContent.isBlank()) return
        viewModelScope.launch {
            val item = SyncItem(id = id, content = newContent)
            syncRepository.saveOrUpdateItemLocal(item)
        }
    }

    // 软删除记录
    fun deleteItem(id: String) {
        viewModelScope.launch { syncRepository.deleteItemLocal(id) }
    }

    override fun onCleared() {
        super.onCleared()
        // 生命周期销毁时关停所有连接释放资源
        ktorSyncServer.stopServer()
        nsdDiscoveryManager.stopDiscovery()
    }
}
