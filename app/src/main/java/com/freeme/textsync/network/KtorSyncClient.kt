package com.freeme.textsync.network

import android.util.Log
import com.freeme.textsync.data.local.entity.SyncItem
import com.freeme.textsync.repository.SyncRepository
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

@Singleton
class KtorSyncClient
@Inject
constructor(
        private val nsdDiscoveryManager: NsdDiscoveryManager,
        private val syncRepository: SyncRepository
) {
    private val client =
            HttpClient(CIO) {
                install(ContentNegotiation) {
                    json(
                            Json {
                                prettyPrint = true
                                isLenient = true
                                ignoreUnknownKeys = true
                            }
                    )
                }
            }

    companion object {
        private const val MAX_RETRY = 3
        private const val RETRY_DELAY_MS = 2000L
    }

    // 记录已经发起过连接请求的设备，避免重复弹窗
    private val requestedDevices = mutableSetOf<String>()

    fun startListening() {
        // 1. 监听 NSD 发现的节点变化，实现白名单设备自动重连
        CoroutineScope(Dispatchers.IO).launch {
            nsdDiscoveryManager.discoveredNodes.collect { nodes ->
                val authorizedDevices = syncRepository.authorizedDevices.firstOrNull() ?: emptyList()
                val authorizedIds = authorizedDevices.map { it.deviceId }.toSet()

                nodes.forEach { node ->
                    // 如果该设备在白名单中，且目前本地没有有效的连接 Token（或需要刷新状态），则尝试“请求连接”
                    // 实际上 requestConnection 内部已处理了“已授权则跳过”的逻辑
                    if (node.name in authorizedIds) {
                        requestConnection(node)
                    }
                }
            }
        }

        // 2. 监听本地发出的 UI 最新变化并只推送给白名单设备
        CoroutineScope(Dispatchers.IO).launch {
            syncRepository.localChanges.collectLatest { item -> broadcastToWhitelistedNodes(item) }
        }
    }

    /** 手动发起连接请求。由 UI 触发。 */
    suspend fun requestConnection(node: DiscoveredNode) {
        try {
            val targetDeviceId = node.name
            val baseUrl = "http://${node.ip}:${node.port}"

            // 已在白名单中，不需要请求
            val authDevice = syncRepository.getDeviceAuth(targetDeviceId)
            if (authDevice != null && authDevice.token != null && !authDevice.isBlocked) {
                Log.d("KtorSyncClient", "设备 [${node.name}] 已授权，无需请求连接")
                return
            }

            // 已在黑名单中，不需要请求
            if (authDevice != null && authDevice.isBlocked) {
                Log.d("KtorSyncClient", "设备 [${node.name}] 已拉黑，跳过")
                return
            }

            val myDeviceName = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"
            val myDeviceId = myDeviceName

            Log.d("KtorSyncClient", "发现新设备 [${node.name}]，发起连接请求...")
            val authResponse =
                    client.post("$baseUrl/api/request_connect") {
                        contentType(ContentType.Application.Json)
                        setBody(
                                com.freeme.textsync.network.model.DeviceInfo(
                                        myDeviceId,
                                        myDeviceName
                                )
                        )
                    }

            when (authResponse.status.value) {
                403 -> {
                    Log.e("KtorSyncClient", "被对方 [${node.name}] 拒绝连接（黑名单）")
                    return
                }
                200 -> {
                    Log.d("KtorSyncClient", "设备 [${node.name}] 已授权，直接同步")
                    return
                }
            }

            // 202 = pending，等待对方通过 /api/connection_accepted 主动回调
            Log.d("KtorSyncClient", "已向 [${node.name}] 发送连接请求，等待对方确认...")
            syncRepository.addSentRequest(targetDeviceId)
        } catch (e: Exception) {
            Log.e("KtorSyncClient", "与设备 [${node.name}] 连接请求失败", e)
            e.printStackTrace()
        }
    }

    /** 当本设备接受了对方的连接请求后，主动回调对方的服务器告知已授权。 */
    suspend fun notifyConnectionAccepted(deviceId: String, token: String) {
        try {
            val targetNode = findNodeByName(deviceId) ?: return
            val baseUrl = "http://${targetNode.ip}:${targetNode.port}"
            val myDeviceName = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"

            Log.d("KtorSyncClient", "主动通知 [$deviceId] 连接已接受...")
            client.post("$baseUrl/api/connection_accepted") {
                contentType(ContentType.Application.Json)
                header("X-Auth-Token", token)
                setBody(com.freeme.textsync.network.model.DeviceInfo(myDeviceName, myDeviceName))
            }
            Log.d("KtorSyncClient", "已成功通知 [$deviceId] 连接已接受")
        } catch (e: Exception) {
            Log.e("KtorSyncClient", "通知 [$deviceId] 连接接受失败", e)
        }
    }

    /** A 取消发送给 B 的连接请求 */
    suspend fun cancelConnectionRequest(deviceId: String) {
        try {
            syncRepository.removeSentRequest(deviceId)
            val targetNode = findNodeByName(deviceId) ?: return
            val baseUrl = "http://${targetNode.ip}:${targetNode.port}"
            val myDeviceName = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"

            Log.d("KtorSyncClient", "取消发给 [$deviceId] 的连接请求...")
            client.post("$baseUrl/api/cancel_connect") {
                contentType(ContentType.Application.Json)
                setBody(com.freeme.textsync.network.model.DeviceInfo(myDeviceName, myDeviceName))
            }
        } catch (e: Exception) {
            Log.e("KtorSyncClient", "取消 [$deviceId] 连接请求失败", e)
        }
    }

    /** B 拒绝连接后通知 A 清除等待状态 */
    suspend fun notifyConnectionRejected(deviceId: String) {
        try {
            val targetNode = findNodeByName(deviceId) ?: return
            val baseUrl = "http://${targetNode.ip}:${targetNode.port}"
            val myDeviceName = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"

            Log.d("KtorSyncClient", "通知 [$deviceId] 连接已拒绝...")
            client.post("$baseUrl/api/connection_rejected") {
                contentType(ContentType.Application.Json)
                setBody(com.freeme.textsync.network.model.DeviceInfo(myDeviceName, myDeviceName))
            }
        } catch (e: Exception) {
            Log.e("KtorSyncClient", "通知 [$deviceId] 拒绝失败", e)
        }
    }

    /** 断开连接后通知对方也删除授权 */
    suspend fun notifyDisconnect(deviceId: String) {
        try {
            val targetNode = findNodeByName(deviceId) ?: return
            val baseUrl = "http://${targetNode.ip}:${targetNode.port}"
            val myDeviceName = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"

            Log.d("KtorSyncClient", "通知 [$deviceId] 断开连接...")
            client.post("$baseUrl/api/disconnect") {
                contentType(ContentType.Application.Json)
                setBody(com.freeme.textsync.network.model.DeviceInfo(myDeviceName, myDeviceName))
            }
        } catch (e: Exception) {
            Log.e("KtorSyncClient", "通知 [$deviceId] 断开失败", e)
        }
    }

    /** 在已发现节点中查找目标设备 */
    private fun findNodeByName(deviceId: String): DiscoveredNode? {
        val node = nsdDiscoveryManager.discoveredNodes.value.find { it.name == deviceId }
        if (node == null) {
            Log.w("KtorSyncClient", "未找到设备 [$deviceId] 的网络地址")
        }
        return node
    }

    /** 只推送给已授权（白名单）的已发现节点。 */
    private suspend fun broadcastToWhitelistedNodes(item: SyncItem) {
        val nodes = nsdDiscoveryManager.discoveredNodes.value
        if (nodes.isEmpty()) {
            Log.d("KtorSyncClient", "No nodes available for broadcasting item ${item.id}")
            return
        }

        // 获取白名单设备列表
        val authorizedDevices = syncRepository.authorizedDevices.firstOrNull() ?: emptyList()
        val authorizedIds = authorizedDevices.map { it.deviceId }.toSet()

        nodes.forEach { node ->
            val targetDeviceId = node.name
            if (targetDeviceId in authorizedIds) {
                CoroutineScope(Dispatchers.IO).launch { pushWithRetry(node, item) }
            } else {
                Log.d("KtorSyncClient", "设备 [${node.name}] 不在白名单，跳过推送")
            }
        }
    }

    /** 带有重试的推送逻辑，此时已确认设备在白名单中。 */
    private suspend fun pushWithRetry(node: DiscoveredNode, item: SyncItem) {
        var attempt = 0
        while (attempt < MAX_RETRY) {
            try {
                val baseUrl = "http://${node.ip}:${node.port}"
                val targetDeviceId = node.name

                val authDevice = syncRepository.getDeviceAuth(targetDeviceId)
                val token = authDevice?.token

                if (token == null) {
                    Log.w("KtorSyncClient", "设备 [${node.name}] 在白名单但无 Token，跳过")
                    return
                }

                val url = "$baseUrl/api/sync"
                Log.d("KtorSyncClient", "推送 [${node.name}] attempt=${attempt + 1}, url=$url")
                val response =
                        client.post(url) {
                            header("Authorization", "Bearer $token")
                            contentType(ContentType.Application.Json)
                            setBody(item)
                        }

                if (response.status.value == 401) {
                    Log.w("KtorSyncClient", "Token 失效 [${node.name}]，删除本地 Token")
                    syncRepository.deleteDeviceAuth(targetDeviceId)
                    return
                }

                return // 成功
            } catch (e: Exception) {
                attempt++
                Log.w("KtorSyncClient", "推送至 [${node.name}] 失败 (attempt $attempt/$MAX_RETRY)", e)
                if (attempt < MAX_RETRY) {
                    delay(RETRY_DELAY_MS * attempt)
                }
            }
        }
        Log.e("KtorSyncClient", "推送至 [${node.name}] 达到最大重试次数，放弃本次推送")
    }
}
