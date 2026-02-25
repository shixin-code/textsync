package com.example.textsync.repository

import com.example.textsync.data.local.dao.SyncDao
import com.example.textsync.data.local.entity.SyncItem
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

@Singleton
class SyncRepository @Inject constructor(private val syncDao: SyncDao) {
    // 监听本地存活的数据
    val activeItems: Flow<List<SyncItem>> = syncDao.getAllActiveItems()

    // 新增或更新某一条目
    suspend fun saveOrUpdateItem(item: SyncItem) {
        val oldItem = syncDao.getItemById(item.id)
        if (oldItem == null || item.updatedAt > oldItem.updatedAt) {
            syncDao.insertOrUpdate(item)
            // TODO: 后续触发网络层发送该 Item 给其他局域网节点
        }
    }

    // 软删除某一条目
    suspend fun deleteItem(id: String) {
        val now = System.currentTimeMillis()
        syncDao.softDelete(id, now)
        // TODO: 后续触发网络层发送已删除状态 (带最新时间戳) 给其他节点
    }
}
