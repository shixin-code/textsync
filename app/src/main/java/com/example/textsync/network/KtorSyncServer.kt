package com.example.textsync.network

import android.util.Log
import com.example.textsync.data.local.entity.SyncItem
import com.example.textsync.repository.SyncRepository
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.ApplicationEngine
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

@Singleton
class KtorSyncServer
@Inject
constructor(
        private val syncRepository: SyncRepository,
        private val nsdDiscoveryManager: NsdDiscoveryManager
) {
    private var server: ApplicationEngine? = null

    // 服务器启动后绑定的可用端口
    private val _boundPort = MutableStateFlow<Int?>(null)
    val boundPort: StateFlow<Int?> = _boundPort.asStateFlow()

    fun startServer() {
        if (server != null) return

        // CIO 引擎以端口 0 启动会自动分配可用端口
        server =
                embeddedServer(CIO, port = 0) {
                            install(ContentNegotiation) {
                                json(
                                        Json {
                                            prettyPrint = true
                                            isLenient = true
                                            ignoreUnknownKeys = true
                                        }
                                )
                            }

                            routing {
                                post("/sync/item") {
                                    try {
                                        val item = call.receive<SyncItem>()
                                        Log.d("KtorSyncServer", "Received sync item: ${item.id}")
                                        // 基于 LWW (Last-Write-Wins) 处理冲突与覆盖
                                        syncRepository.saveOrUpdateItemFromNetwork(item)
                                        call.respond(mapOf("status" to "success"))
                                    } catch (e: Exception) {
                                        Log.e("KtorSyncServer", "Route /sync/item error", e)
                                        call.respond(
                                                mapOf("status" to "error", "message" to e.message)
                                        )
                                    }
                                }
                            }
                        }
                        .start(wait = false)

        // 自动分配的端口并注册到 NSD
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val resolvedPort = server?.resolvedConnectors()?.firstOrNull()?.port
                if (resolvedPort != null && resolvedPort > 0) {
                    _boundPort.value = resolvedPort
                    nsdDiscoveryManager.registerService(resolvedPort)
                    Log.d(
                            "KtorSyncServer",
                            "Server started on port $resolvedPort and registered to NSD"
                    )
                } else {
                    Log.e("KtorSyncServer", "Failed to resolve port for started embedded server")
                }
            } catch (e: Exception) {
                Log.e("KtorSyncServer", "Error getting resolved connectors", e)
            }
        }
    }

    fun stopServer() {
        nsdDiscoveryManager.stopRegistration()
        server?.stop(1000, 2000)
        server = null
    }
}
