package com.freeme.textsync.network

import android.util.Log
import com.freeme.textsync.data.local.entity.SyncItem
import com.freeme.textsync.di.ApplicationScope
import com.freeme.textsync.repository.SyncRepository
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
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
        private val syncRepository: SyncRepository,
        @ApplicationScope private val appScope: CoroutineScope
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

    // 待推送队列：deviceId -> 待推送的 SyncItem 列表（推送失败时入队）
    private val pendingSyncQueue = ConcurrentHashMap<String, MutableList<SyncItem>>()

    // 记录每个设备最后一次成功同步的时间戳，用于增量拉取
    private val lastSyncTimestamps = ConcurrentHashMap<String, Long>()

    // 记录已经触发过重连补偿的设备（避免同一节点反复触发）
    private val reconnectedDevices = mutableSetOf<String>()

    fun startListening() {
        // 1. 监听 NSD 发现的节点变化，实现白名单设备自动重连 + 增量拉取补偿
        appScope.launch {
            nsdDiscoveryManager.discoveredNodes.collect { nodes ->
                val authorizedDevices = syncRepository.authorizedDevices.firstOrNull() ?: emptyList()
                val authorizedIds = authorizedDevices.map { it.deviceId }.toSet()

                // 清除已离线的设备的重连标记
                val currentNodeNames = nodes.map { it.name }.toSet()
                reconnectedDevices.removeAll { it !in currentNodeNames }

                nodes.forEach { node ->
                    if (node.name in authorizedIds) {
                        requestConnection(node)

                        // 已授权设备重新上线 → 触发一次增量拉取 + 积压重推
                        if (node.name !in reconnectedDevices) {
                            reconnectedDevices.add(node.name)
                            launch {
                                pullFromDevice(node)
                                retryPendingItems(node)
                            }
                        }
                    }
                }
            }
        }

        // 2. 监听本地发出的 UI 最新变化并只推送给白名单设备
        appScope.launch {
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

    // ==================== 同步可靠性核心逻辑 ====================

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
                appScope.launch { pushWithRetry(node, item) }
            } else {
                Log.d("KtorSyncClient", "设备 [${node.name}] 不在白名单，跳过推送")
            }
        }
    }

    /** 带有重试的推送逻辑。失败后条目入待推送队列，不再静默丢弃。 */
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

                // 推送成功，更新最后同步时间戳
                lastSyncTimestamps[targetDeviceId] = System.currentTimeMillis()
                return
            } catch (e: Exception) {
                attempt++
                Log.w("KtorSyncClient", "推送至 [${node.name}] 失败 (attempt $attempt/$MAX_RETRY)", e)
                if (attempt < MAX_RETRY) {
                    delay(RETRY_DELAY_MS * attempt)
                }
            }
        }
        // 达到最大重试次数 → 入待推送队列等待设备重连后补偿
        Log.w("KtorSyncClient", "推送至 [${node.name}] 达到最大重试，加入待推送队列")
        addToPendingQueue(node.name, item)
    }

    /** 将推送失败的条目加入设备对应的待推送队列 */
    private fun addToPendingQueue(deviceId: String, item: SyncItem) {
        val queue = pendingSyncQueue.getOrPut(deviceId) { mutableListOf() }
        synchronized(queue) {
            // 去重：同 ID 条目只保留 updatedAt 最新的
            queue.removeAll { it.id == item.id }
            queue.add(item)
        }
        Log.d("KtorSyncClient", "待推送队列 [$deviceId]: ${queue.size} 条积压")
    }

    /** 设备重连后，批量重推该设备的积压条目 */
    private suspend fun retryPendingItems(node: DiscoveredNode) {
        val deviceId = node.name
        val queue = pendingSyncQueue[deviceId] ?: return
        val items: List<SyncItem>
        synchronized(queue) {
            if (queue.isEmpty()) return
            items = queue.toList()
            queue.clear()
        }

        Log.d("KtorSyncClient", "设备 [$deviceId] 重连，批量重推 ${items.size} 条积压数据")
        try {
            val authDevice = syncRepository.getDeviceAuth(deviceId)
            val token = authDevice?.token ?: return

            val baseUrl = "http://${node.ip}:${node.port}"
            val response = client.post("$baseUrl/api/sync/batch") {
                header("Authorization", "Bearer $token")
                contentType(ContentType.Application.Json)
                setBody(items)
            }

            if (response.status.value in 200..299) {
                Log.d("KtorSyncClient", "批量重推至 [$deviceId] 成功，共 ${items.size} 条")
                lastSyncTimestamps[deviceId] = System.currentTimeMillis()
            } else {
                Log.w("KtorSyncClient", "批量重推至 [$deviceId] 失败 (HTTP ${response.status.value})，重新入队")
                items.forEach { addToPendingQueue(deviceId, it) }
            }
        } catch (e: Exception) {
            Log.e("KtorSyncClient", "批量重推至 [$deviceId] 异常，重新入队", e)
            items.forEach { addToPendingQueue(deviceId, it) }
        }
    }

    /** 从对方设备增量拉取数据（重连时触发） */
    private suspend fun pullFromDevice(node: DiscoveredNode) {
        val deviceId = node.name
        try {
            val authDevice = syncRepository.getDeviceAuth(deviceId)
            val token = authDevice?.token ?: return

            val since = lastSyncTimestamps[deviceId] ?: 0L
            val baseUrl = "http://${node.ip}:${node.port}"

            Log.d("KtorSyncClient", "从 [$deviceId] 增量拉取 since=$since ...")
            val response = client.get("$baseUrl/api/sync/pull") {
                header("Authorization", "Bearer $token")
                parameter("since", since)
            }

            if (response.status.value == 200) {
                val items: List<SyncItem> = response.body()
                if (items.isNotEmpty()) {
                    syncRepository.saveOrUpdateItemsFromNetwork(items)
                    Log.d("KtorSyncClient", "从 [$deviceId] 拉取到 ${items.size} 条数据并合并")
                } else {
                    Log.d("KtorSyncClient", "从 [$deviceId] 拉取无新数据")
                }
                lastSyncTimestamps[deviceId] = System.currentTimeMillis()
            } else if (response.status.value == 401) {
                Log.w("KtorSyncClient", "拉取 [$deviceId] Token 失效")
                syncRepository.deleteDeviceAuth(deviceId)
            } else {
                Log.w("KtorSyncClient", "拉取 [$deviceId] 失败 (HTTP ${response.status.value})")
            }
        } catch (e: Exception) {
            Log.e("KtorSyncClient", "从 [$deviceId] 增量拉取异常", e)
        }
    }
}

