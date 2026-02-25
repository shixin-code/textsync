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

    // 内存中维护的待确认请求队列
    private val _pendingRequestsQueue = mutableMapOf<String, DeviceInfo>()

    // 发射给UI层的待确认设备连接请求流（StateFlow 以便 UI 在设为 null 后自动关闭弹窗）
    private val _pendingRequestFlow = MutableStateFlow<DeviceInfo?>(null)
    val pendingRequestFlow: StateFlow<DeviceInfo?> = _pendingRequestFlow.asStateFlow()

    // 设备认证状态流
    val authorizedDevices: Flow<List<DeviceAuth>> = deviceAuthDao.getAuthorizedDevices()
    val blockedDevices: Flow<List<DeviceAuth>> = deviceAuthDao.getBlockedDevices()

    fun getPendingRequest(deviceId: String): DeviceInfo? {
        return _pendingRequestsQueue[deviceId]
    }

    fun hasPendingRequest(deviceId: String): Boolean {
        return _pendingRequestsQueue.containsKey(deviceId)
    }

    fun addPendingRequest(deviceInfo: DeviceInfo) {
        _pendingRequestsQueue[deviceInfo.deviceId] = deviceInfo
        _pendingRequestFlow.value = deviceInfo
    }

    fun removePendingRequest(deviceId: String) {
        _pendingRequestsQueue.remove(deviceId)
        // 如果当前弹窗对应的就是这个设备，则关闭弹窗
        if (_pendingRequestFlow.value?.deviceId == deviceId) {
            _pendingRequestFlow.value = null
        }
    }

    suspend fun getDeviceAuth(deviceId: String): DeviceAuth? {
        return deviceAuthDao.getDeviceAuth(deviceId)
    }

    suspend fun saveOrUpdateDeviceAuth(deviceAuth: DeviceAuth) {
        deviceAuthDao.insertOrUpdate(deviceAuth)
        removePendingRequest(deviceAuth.deviceId)
    }

    suspend fun deleteDeviceAuth(deviceId: String) {
        deviceAuthDao.deleteDeviceAuth(deviceId)
        removePendingRequest(deviceId)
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
}
