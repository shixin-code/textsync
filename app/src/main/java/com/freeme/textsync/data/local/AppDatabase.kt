package com.freeme.textsync.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import com.freeme.textsync.data.local.dao.DeviceAuthDao
import com.freeme.textsync.data.local.dao.SyncDao
import com.freeme.textsync.data.local.entity.DeviceAuth
import com.freeme.textsync.data.local.entity.SyncItem

@Database(entities = [SyncItem::class, DeviceAuth::class], version = 2, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun syncDao(): SyncDao
    abstract fun deviceAuthDao(): DeviceAuthDao
}
