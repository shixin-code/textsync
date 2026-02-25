package com.freeme.textsync.network

import android.util.Log
import com.freeme.textsync.data.local.entity.SyncItem
import com.freeme.textsync.repository.SyncRepository
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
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

    /** 带有指数退避重试的推送逻辑。 当网络抖动导致某次推送失败时，最多重试 [MAX_RETRY] 次。 */
    private suspend fun pushWithRetry(node: DiscoveredNode, item: SyncItem) {
        var attempt = 0
        while (attempt < MAX_RETRY) {
            try {
                val url = "http://${node.ip}:${node.port}/sync/item"
                Log.d("KtorSyncClient", "推送 [${node.name}] attempt=${attempt + 1}, url=$url")
                client.post(url) {
                    contentType(ContentType.Application.Json)
                    setBody(item)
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
