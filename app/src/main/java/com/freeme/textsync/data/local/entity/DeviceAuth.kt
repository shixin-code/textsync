package com.freeme.textsync.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "device_auth")
data class DeviceAuth(
    @PrimaryKey val deviceId: String,
    val deviceName: String,
    val token: String?,
    val isBlocked: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)
