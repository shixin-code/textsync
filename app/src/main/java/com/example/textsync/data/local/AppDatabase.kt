package com.example.textsync.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import com.example.textsync.data.local.dao.SyncDao
import com.example.textsync.data.local.entity.SyncItem

@Database(entities = [SyncItem::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun syncDao(): SyncDao
}
