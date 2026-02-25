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

    fun startListening() {
        // 监听本地发出的 UI 最新变化并触发局域网广播
        CoroutineScope(Dispatchers.IO).launch {
            syncRepository.localChanges.collectLatest { item -> broadcastToDiscoveredNodes(item) }
        }
    }

    private suspend fun broadcastToDiscoveredNodes(item: SyncItem) {
        val nodes = nsdDiscoveryManager.discoveredNodes.value
        if (nodes.isEmpty()) {
            Log.d("KtorSyncClient", "No nodes available for broadcasting item ${item.id}")
            return
        }

        nodes.forEach { node ->
            // 对每个设备发起异步的推流请求（带重试）
            CoroutineScope(Dispatchers.IO).launch { pushWithRetry(node, item) }
        }
    }

    /** 带有指数退避重试的推送逻辑，加入鉴权。 */
    private suspend fun pushWithRetry(node: DiscoveredNode, item: SyncItem) {
        var attempt = 0
        while (attempt < MAX_RETRY) {
            try {
                // 读取本地设备 ID（此处为了简便可用 UUID，实际应当从公共配置读取）
                val myDeviceId = "device_id_placeholder"
                val myDeviceName = "My Device"
                val baseUrl = "http://${node.ip}:${node.port}"
                val targetDeviceId = "${node.ip}:${node.port}" // Fallback to IP:Port as deviceId

                // 1. 检查是否有授权 Token
                val authDevice = syncRepository.getDeviceAuth(targetDeviceId)
                var token = authDevice?.token

                // 2. 如果没有 Token，或是对方返回未授权，则请求连接
                if (token == null) {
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

                    if (authResponse.status.value == 403) {
                        Log.e("KtorSyncClient", "被对方 [${node.name}] 拒绝连接")
                        return
                    }

                    // 轮询等待确认
                    var pollingStatus = 202
                    while (pollingStatus == 202) {
                        delay(2000)
                        val statusResponse = client.get("$baseUrl/api/check_status/$myDeviceId")
                        pollingStatus = statusResponse.status.value
                        if (pollingStatus == 200) {
                            // 由于使用了 JSON kotlinx，简化处理，真实项目应定义 ResponseData class
                            // 假设在这里可以解析出 Token 然后存本地
                            val responseBody = statusResponse.body<Map<String, String>>()
                            token = responseBody["token"]
                            if (token != null) {
                                syncRepository.saveOrUpdateDeviceAuth(
                                        com.freeme.textsync.data.local.entity.DeviceAuth(
                                                targetDeviceId,
                                                node.name,
                                                token
                                        )
                                )
                            }
                        } else if (pollingStatus == 403) {
                            Log.e("KtorSyncClient", "被对方 [${node.name}] 拒绝或拉黑")
                            return
                        }
                    }
                }

                if (token == null) return

                val url = "$baseUrl/api/sync"
                Log.d("KtorSyncClient", "推送 [${node.name}] attempt=${attempt + 1}, url=$url")
                val response =
                        client.post(url) {
                            header("Authorization", "Bearer $token")
                            contentType(ContentType.Application.Json)
                            setBody(item)
                        }

                if (response.status.value == 401) {
                    Log.w("KtorSyncClient", "Token 失效或未授权 [${node.name}]，尝试重新请求")
                    syncRepository.deleteDeviceAuth(targetDeviceId)
                    attempt++
                    continue
                }

                // 推送成功则终止重试
                return
            } catch (e: Exception) {
                attempt++
                Log.w("KtorSyncClient", "推送至 [${node.name}] 失败 (attempt $attempt/$MAX_RETRY)", e)
                if (attempt < MAX_RETRY) {
                    delay(RETRY_DELAY_MS * attempt) // 简单的线性退避
                }
            }
        }
        Log.e("KtorSyncClient", "推送至 [${node.name}] 达到最大重试次数，放弃本次推送")
    }
}
