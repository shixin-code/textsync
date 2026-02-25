package com.freeme.textsync.network

import android.util.Log
import com.freeme.textsync.data.local.entity.SyncItem
import com.freeme.textsync.repository.SyncRepository
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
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
        // 1. 监听发现的设备变化，立即对新设备发起连接请求
        CoroutineScope(Dispatchers.IO).launch {
            nsdDiscoveryManager.discoveredNodes.collectLatest { nodes ->
                nodes.forEach { node ->
                    val targetDeviceId = "${node.ip}:${node.port}"
                    if (targetDeviceId !in requestedDevices) {
                        requestedDevices.add(targetDeviceId)
                        launch { requestConnectionIfNeeded(node) }
                    }
                }
                // 清理已下线的设备记录
                val currentIds = nodes.map { "${it.ip}:${it.port}" }.toSet()
                requestedDevices.removeAll { it !in currentIds }
            }
        }

        // 2. 监听本地发出的 UI 最新变化并只推送给白名单设备
        CoroutineScope(Dispatchers.IO).launch {
            syncRepository.localChanges.collectLatest { item -> broadcastToWhitelistedNodes(item) }
        }
    }

    /** 设备发现后立即检查并发起连接请求。 如果已授权则无需操作；如果未授权，则向对方服务器发起 request_connect。 */
    private suspend fun requestConnectionIfNeeded(node: DiscoveredNode) {
        try {
            val targetDeviceId = "${node.ip}:${node.port}"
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

            val myDeviceId = android.os.Build.MANUFACTURER + "_" + android.os.Build.MODEL
            val myDeviceName = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"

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

            // 轮询等待确认（202 Accepted = pending）
            var pollingStatus = 202
            while (pollingStatus == 202) {
                delay(2000)
                val statusResponse = client.get("$baseUrl/api/check_status/$myDeviceId")
                pollingStatus = statusResponse.status.value
                if (pollingStatus == 200) {
                    val responseBody = statusResponse.body<Map<String, String>>()
                    val token = responseBody["token"]
                    if (token != null) {
                        syncRepository.saveOrUpdateDeviceAuth(
                                com.freeme.textsync.data.local.entity.DeviceAuth(
                                        targetDeviceId,
                                        node.name,
                                        token
                                )
                        )
                        Log.d("KtorSyncClient", "设备 [${node.name}] 授权成功，token 已保存")
                    }
                } else if (pollingStatus == 403) {
                    Log.e("KtorSyncClient", "被对方 [${node.name}] 拒绝或拉黑")
                    return
                }
            }
        } catch (e: Exception) {
            Log.w("KtorSyncClient", "与设备 [${node.name}] 连接请求失败", e)
        }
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
            val targetDeviceId = "${node.ip}:${node.port}"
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
                val targetDeviceId = "${node.ip}:${node.port}"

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
