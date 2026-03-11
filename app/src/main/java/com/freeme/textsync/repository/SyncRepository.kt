package com.freeme.textsync.repository

import com.freeme.textsync.data.local.dao.DeviceAuthDao
import com.freeme.textsync.data.local.dao.SyncDao
import com.freeme.textsync.data.local.entity.DeviceAuth
import com.freeme.textsync.data.local.entity.SyncItem
import com.freeme.textsync.network.model.DeviceInfo
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

@Singleton
class SyncRepository
@Inject
constructor(private val syncDao: SyncDao, private val deviceAuthDao: DeviceAuthDao) {
    // 监听本地存活的数据，用于界面渲染
    val activeItems: Flow<List<SyncItem>> = syncDao.getAllActiveItems()

    suspend fun getItemById(id: String): SyncItem? = syncDao.getItemById(id)

    // 发射给网络层的本地变更流，网络层收到后推送到其他设备
    private val _localChanges = MutableSharedFlow<SyncItem>(extraBufferCapacity = 64)
    val localChanges = _localChanges.asSharedFlow()

    // 待确认的设备连接请求（直接用 StateFlow 管理不可变 Map，无需额外 backing collection）
    private val _pendingRequestsFlow = MutableStateFlow<Map<String, DeviceInfo>>(emptyMap())
    val pendingRequestsFlow: StateFlow<Map<String, DeviceInfo>> = _pendingRequestsFlow.asStateFlow()

    // 已发送的连接请求集合（A 端的"等待中"状态）
    private val _sentRequestsFlow = MutableStateFlow<Set<String>>(emptySet())
    val sentRequestsFlow: StateFlow<Set<String>> = _sentRequestsFlow.asStateFlow()

    // 设备认证状态流
    val authorizedDevices: Flow<List<DeviceAuth>> = deviceAuthDao.getAuthorizedDevices()
    val blockedDevices: Flow<List<DeviceAuth>> = deviceAuthDao.getBlockedDevices()

    fun getPendingRequest(deviceId: String): DeviceInfo? {
        return _pendingRequestsFlow.value[deviceId]
    }

    fun hasPendingRequest(deviceId: String): Boolean {
        return _pendingRequestsFlow.value.containsKey(deviceId)
    }

    fun addPendingRequest(deviceInfo: DeviceInfo) {
        _pendingRequestsFlow.update { current -> current + (deviceInfo.deviceId to deviceInfo) }
    }

    fun removePendingRequest(deviceId: String) {
        _pendingRequestsFlow.update { current -> current - deviceId }
    }

    fun addSentRequest(deviceId: String) {
        _sentRequestsFlow.update { current -> current + deviceId }
    }

    fun removeSentRequest(deviceId: String) {
        _sentRequestsFlow.update { current -> current - deviceId }
    }

    suspend fun getDeviceAuth(deviceId: String): DeviceAuth? {
        return deviceAuthDao.getDeviceAuth(deviceId)
    }

    suspend fun saveOrUpdateDeviceAuth(deviceAuth: DeviceAuth) {
        deviceAuthDao.insertOrUpdate(deviceAuth)
        removePendingRequest(deviceAuth.deviceId)
        removeSentRequest(deviceAuth.deviceId)
    }

    suspend fun deleteDeviceAuth(deviceId: String) {
        deviceAuthDao.deleteDeviceAuth(deviceId)
        removePendingRequest(deviceId)
        removeSentRequest(deviceId)
    }

    suspend fun updateDeviceBlockStatus(deviceId: String, isBlocked: Boolean) {
        deviceAuthDao.updateBlockStatus(deviceId, isBlocked)
        if (isBlocked) {
            removePendingRequest(deviceId)
        }
    }

    // 从本地 UI 新增或更新某一条目
    suspend fun saveOrUpdateItemLocal(item: SyncItem) {
        val oldItem = syncDao.getItemById(item.id)
        if (oldItem == null || item.updatedAt > oldItem.updatedAt) {
            syncDao.insertOrUpdate(item)
            _localChanges.tryEmit(item)
        }
    }

    // 从本地 UI 批量更新数据（用于手动全部同步）
    suspend fun saveOrUpdateItemsLocal(items: List<SyncItem>) {
        val itemsToUpdate = mutableListOf<SyncItem>()
        for (item in items) {
            val oldItem = syncDao.getItemById(item.id)
            if (oldItem == null || item.updatedAt > oldItem.updatedAt) {
                itemsToUpdate.add(item)
            }
        }
        if (itemsToUpdate.isNotEmpty()) {
            syncDao.insertOrUpdateMany(itemsToUpdate)
            // 分别推送事件
            itemsToUpdate.forEach { _localChanges.tryEmit(it) }
        }
    }

    // 从网络层接收更新
    suspend fun saveOrUpdateItemFromNetwork(item: SyncItem) {
        val oldItem = syncDao.getItemById(item.id)
        if (oldItem == null || item.updatedAt > oldItem.updatedAt) {
            syncDao.insertOrUpdate(item)
            // 网络更新不需要再次丢给 localChanges，防止循环广播风暴
        }
    }

    // 从本地 UI 软删除某一条目
    suspend fun deleteItemLocal(id: String) {
        val now = System.currentTimeMillis()
        syncDao.softDelete(id, now)
        val deletedItem = syncDao.getItemById(id)
        if (deletedItem != null) {
            _localChanges.tryEmit(deletedItem)
        }
    }

    /** 获取指定时间戳之后变更的所有条目（含已删除），用于增量拉取 */
    suspend fun getItemsModifiedAfter(since: Long): List<SyncItem> {
        return syncDao.getItemsModifiedAfter(since)
    }

    /** 批量从网络保存条目（LWW 合并），用于批量同步 / 增量拉取 */
    suspend fun saveOrUpdateItemsFromNetwork(items: List<SyncItem>) {
        items.forEach { item ->
            val oldItem = syncDao.getItemById(item.id)
            if (oldItem == null || item.updatedAt > oldItem.updatedAt) {
                syncDao.insertOrUpdate(item)
            }
        }
    }
}
