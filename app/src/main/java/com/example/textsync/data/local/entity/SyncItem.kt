package com.example.textsync.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "sync_items")
data class SyncItem(
        @PrimaryKey val id: String = UUID.randomUUID().toString(),
        val content: String,
        val updatedAt: Long = System.currentTimeMillis(),
        val isDeleted: Boolean = false
)
