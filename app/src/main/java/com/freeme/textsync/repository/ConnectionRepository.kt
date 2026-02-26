package com.freeme.textsync.repository

import android.util.Log
import com.freeme.textsync.data.local.entity.DeviceAuth
import com.freeme.textsync.network.DiscoveredNode
import com.freeme.textsync.network.KtorSyncClient
import com.freeme.textsync.ui.event.UiEvent
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * 连接管理仓库：封装设备连接请求、接受、拒绝、断开等操作。
 * ViewModel 层通过此仓库间接操作网络层，实现分层解耦。
 * 操作失败时通过 uiEvents 通知 UI 层展示错误信息。
 */
@Singleton
class ConnectionRepository
@Inject
constructor(
    private val syncRepository: SyncRepository,
    private val ktorSyncClient: KtorSyncClient
) {
    private val _uiEvents = MutableSharedFlow<UiEvent>(extraBufferCapacity = 16)
    val uiEvents: SharedFlow<UiEvent> = _uiEvents.asSharedFlow()

    /** 发起连接请求 */
    suspend fun requestConnection(node: DiscoveredNode) {
        try {
            ktorSyncClient.requestConnection(node)
        } catch (e: Exception) {
            Log.e(TAG, "连接请求失败: ${node.name}", e)
            _uiEvents.tryEmit(UiEvent.ShowSnackbar("连接 ${node.name} 失败: ${e.localizedMessage}"))
        }
    }

    /** 取消已发送的连接请求 */
    suspend fun cancelConnectionRequest(deviceId: String) {
        try {
            ktorSyncClient.cancelConnectionRequest(deviceId)
        } catch (e: Exception) {
            Log.e(TAG, "取消连接请求失败: $deviceId", e)
            _uiEvents.tryEmit(UiEvent.ShowSnackbar("取消请求失败: ${e.localizedMessage}"))
        }
    }

    /** 断开连接（删除本地授权 + 通知对方） */
    suspend fun disconnectDevice(deviceId: String) {
        try {
            syncRepository.deleteDeviceAuth(deviceId)
            ktorSyncClient.notifyDisconnect(deviceId)
        } catch (e: Exception) {
            Log.e(TAG, "断开连接失败: $deviceId", e)
            _uiEvents.tryEmit(UiEvent.ShowSnackbar("断开设备失败: ${e.localizedMessage}"))
        }
    }

    /** 接受对方的连接请求 */
    suspend fun acceptConnection(deviceId: String, deviceName: String) {
        try {
            val token = UUID.randomUUID().toString()
            val auth = DeviceAuth(
                deviceId = deviceId,
                deviceName = deviceName,
                token = token,
                isBlocked = false
            )
            syncRepository.saveOrUpdateDeviceAuth(auth)
            ktorSyncClient.notifyConnectionAccepted(deviceId, token)
        } catch (e: Exception) {
            Log.e(TAG, "接受连接失败: $deviceId", e)
            _uiEvents.tryEmit(UiEvent.ShowSnackbar("接受连接失败: ${e.localizedMessage}"))
        }
    }

    /** 拒绝对方的连接请求 */
    suspend fun rejectConnection(deviceId: String) {
        try {
            syncRepository.removePendingRequest(deviceId)
            ktorSyncClient.notifyConnectionRejected(deviceId)
        } catch (e: Exception) {
            Log.e(TAG, "拒绝连接失败: $deviceId", e)
            _uiEvents.tryEmit(UiEvent.ShowSnackbar("拒绝连接失败: ${e.localizedMessage}"))
        }
    }

    /** 拉黑设备 */
    suspend fun blockDevice(deviceId: String, deviceName: String) {
        try {
            val auth = DeviceAuth(
                deviceId = deviceId,
                deviceName = deviceName,
                token = null,
                isBlocked = true
            )
            syncRepository.saveOrUpdateDeviceAuth(auth)
        } catch (e: Exception) {
            Log.e(TAG, "拉黑设备失败: $deviceId", e)
            _uiEvents.tryEmit(UiEvent.ShowSnackbar("拉黑设备失败: ${e.localizedMessage}"))
        }
    }

    /** 解除拉黑 */
    suspend fun unblockDevice(deviceId: String) {
        try {
            syncRepository.deleteDeviceAuth(deviceId)
        } catch (e: Exception) {
            Log.e(TAG, "解除拉黑失败: $deviceId", e)
            _uiEvents.tryEmit(UiEvent.ShowSnackbar("解除拉黑失败: ${e.localizedMessage}"))
        }
    }

    companion object {
        private const val TAG = "ConnectionRepository"
    }
}
