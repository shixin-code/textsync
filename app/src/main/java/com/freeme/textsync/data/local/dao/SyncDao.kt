package com.freeme.textsync.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.freeme.textsync.data.local.entity.SyncItem
import kotlinx.coroutines.flow.Flow

@Dao
interface SyncDao {
    @Query("SELECT * FROM sync_items WHERE isDeleted = 0 ORDER BY updatedAt DESC")
    fun getAllActiveItems(): Flow<List<SyncItem>>

    @Query("SELECT * FROM sync_items WHERE id = :id") suspend fun getItemById(id: String): SyncItem?

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertOrUpdate(item: SyncItem)

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertOrUpdateMany(items: List<SyncItem>)

    @Query("UPDATE sync_items SET isDeleted = 1, updatedAt = :updatedAt WHERE id = :id")
    suspend fun softDelete(id: String, updatedAt: Long = System.currentTimeMillis())

    @Query("SELECT * FROM sync_items") suspend fun getAllItemsSnapshot(): List<SyncItem>

    /** 获取指定时间戳之后变更的条目（含已软删除的），用于增量拉取 */
    @Query("SELECT * FROM sync_items WHERE updatedAt > :since ORDER BY updatedAt ASC")
    suspend fun getItemsModifiedAfter(since: Long): List<SyncItem>
}
