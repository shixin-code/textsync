package com.freeme.textsync.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.freeme.textsync.data.local.entity.DeviceAuth
import kotlinx.coroutines.flow.Flow

@Dao
interface DeviceAuthDao {
    @Query("SELECT * FROM device_auth WHERE deviceId = :deviceId")
    suspend fun getDeviceAuth(deviceId: String): DeviceAuth?

    @Query("SELECT * FROM device_auth WHERE isBlocked = 0")
    fun getAuthorizedDevices(): Flow<List<DeviceAuth>>

    @Query("SELECT * FROM device_auth WHERE isBlocked = 1")
    fun getBlockedDevices(): Flow<List<DeviceAuth>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdate(deviceAuth: DeviceAuth)

    @Query("DELETE FROM device_auth WHERE deviceId = :deviceId")
    suspend fun deleteDeviceAuth(deviceId: String)

    @Query("UPDATE device_auth SET isBlocked = :isBlocked WHERE deviceId = :deviceId")
    suspend fun updateBlockStatus(deviceId: String, isBlocked: Boolean)
}
