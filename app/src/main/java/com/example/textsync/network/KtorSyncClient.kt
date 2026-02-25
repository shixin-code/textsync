package com.example.textsync.network

import android.util.Log
import com.example.textsync.data.local.entity.SyncItem
import com.example.textsync.repository.SyncRepository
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
            // 对每个设备发起异步的推流请求
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val url = "http://${node.ip}:${node.port}/sync/item"
                    Log.d("KtorSyncClient", "Pushing update to Node [${node.name}] at $url")
                    client.post(url) {
                        contentType(ContentType.Application.Json)
                        setBody(item)
                    }
                } catch (e: Exception) {
                    Log.e("KtorSyncClient", "Failed to push update to Node [${node.name}]", e)
                }
            }
        }
    }
}
