package com.freeme.textsync.repository

import com.freeme.textsync.data.local.dao.SyncDao
import com.freeme.textsync.data.local.entity.SyncItem
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

@Singleton
class SyncRepository @Inject constructor(private val syncDao: SyncDao) {
    // 监听本地存活的数据，用于界面渲染
    val activeItems: Flow<List<SyncItem>> = syncDao.getAllActiveItems()

    suspend fun getItemById(id: String): SyncItem? = syncDao.getItemById(id)

    // 发射给网络层的本地变更流，网络层收到后推送到其他设备
    private val _localChanges = MutableSharedFlow<SyncItem>(extraBufferCapacity = 64)
    val localChanges = _localChanges.asSharedFlow()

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
