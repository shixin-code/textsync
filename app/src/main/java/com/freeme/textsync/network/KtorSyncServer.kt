package com.freeme.textsync.network

import android.util.Log
import com.freeme.textsync.data.local.entity.SyncItem
import com.freeme.textsync.di.ApplicationScope
import com.freeme.textsync.network.model.DeviceInfo
import com.freeme.textsync.repository.SyncRepository
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.ApplicationEngine
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.header
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

@Singleton
class KtorSyncServer
@Inject
constructor(
    private val syncRepository: SyncRepository,
        private val nsdDiscoveryManager: NsdDiscoveryManager,
        @ApplicationScope private val appScope: CoroutineScope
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
                                // 心跳检测端点，轻量响应用于节点存活检查
                                get("/api/ping") {
                                    call.respond(mapOf("status" to "pong"))
                                }

                                post("/api/request_connect") {
                                    try {
                                        val request = call.receive<DeviceInfo>()
                                        val deviceId = request.deviceId

                                        // 检查是否在黑名单
                                        val blocked =
                                            syncRepository.blockedDevices.firstOrNull()?.any {
                                                it.deviceId == deviceId
                                                } == true
                                        if (blocked) {
                                            call.respond(
                                                HttpStatusCode.Forbidden,
                                                    mapOf("status" to "blocked")
                                            )
                                            return@post
                                        }

                                        // 检查是否已授权
                                        val authorized =
                                            syncRepository.authorizedDevices.firstOrNull()
                                                    ?.any { it.deviceId == deviceId } == true
                                        if (authorized) {
                                            call.respond(
                                                HttpStatusCode.OK,
                                                    mapOf("status" to "already_authorized")
                                            )
                                            return@post
                                        }

                                        // 如果没有在待确认列表中，则加入
                                        if (!syncRepository.hasPendingRequest(deviceId)) {
                                            syncRepository.addPendingRequest(request)
                                        }

                                        call.respond(
                                            HttpStatusCode.Accepted,
                                                mapOf("status" to "pending")
                                        )
                                    } catch (e: Exception) {
                                        Log.e(
                                            "KtorSyncServer",
                                                "Route /api/request_connect error",
                                                e
                                        )
                                        call.respond(
                                            HttpStatusCode.BadRequest,
                                                mapOf("status" to "error", "message" to e.message)
                                        )
                                    }
                                }

                                // 对方接受连接后主动回调此接口，推送 token 给发起方
                                post("/api/connection_accepted") {
                                    try {
                                        val request = call.receive<DeviceInfo>()
                                        val token = call.request.header("X-Auth-Token")
                                        if (token.isNullOrBlank()) {
                                            call.respond(
                                                HttpStatusCode.BadRequest,
                                                    mapOf(
                                                        "status" to "error",
                                                            "message" to "missing token"
                                                    )
                                            )
                                            return@post
                                        }

                                        Log.d(
                                            "KtorSyncServer",
                                                "收到对方 [${request.deviceName}] 的连接确认，token=$token"
                                        )
                                        syncRepository.saveOrUpdateDeviceAuth(
                                            com.freeme.textsync.data.local.entity.DeviceAuth(
                                                    deviceId = request.deviceId,
                                                        deviceName = request.deviceName,
                                                        token = token
                                                )
                                        )
                                        call.respond(
                                            HttpStatusCode.OK,
                                                mapOf("status" to "accepted")
                                        )
                                    } catch (e: Exception) {
                                        Log.e(
                                            "KtorSyncServer",
                                                "Route /api/connection_accepted error",
                                                e
                                        )
                                        call.respond(
                                            HttpStatusCode.BadRequest,
                                                mapOf("status" to "error", "message" to e.message)
                                        )
                                    }
                                }

                                // A 取消了发给 B 的连接请求
                                post("/api/cancel_connect") {
                                    try {
                                        val request = call.receive<DeviceInfo>()
                                        Log.d(
                                            "KtorSyncServer",
                                                "设备 [${request.deviceName}] 取消了连接请求"
                                        )
                                        syncRepository.removePendingRequest(request.deviceId)
                                        call.respond(
                                            HttpStatusCode.OK,
                                                mapOf("status" to "cancelled")
                                        )
                                    } catch (e: Exception) {
                                        Log.e(
                                            "KtorSyncServer",
                                                "Route /api/cancel_connect error",
                                                e
                                        )
                                        call.respond(
                                            HttpStatusCode.BadRequest,
                                                mapOf("status" to "error", "message" to e.message)
                                        )
                                    }
                                }

                                // B 拒绝了 A 的连接请求，通知 A 清除等待状态
                                post("/api/connection_rejected") {
                                    try {
                                        val request = call.receive<DeviceInfo>()
                                        Log.d("KtorSyncServer", "设备 [${request.deviceName}] 拒绝了连接")
                                        syncRepository.removeSentRequest(request.deviceId)
                                        call.respond(
                                            HttpStatusCode.OK,
                                                mapOf("status" to "rejected")
                                        )
                                    } catch (e: Exception) {
                                        Log.e(
                                            "KtorSyncServer",
                                                "Route /api/connection_rejected error",
                                                e
                                        )
                                        call.respond(
                                            HttpStatusCode.BadRequest,
                                                mapOf("status" to "error", "message" to e.message)
                                        )
                                    }
                                }

                                // 对方断开连接，本地也需要删除授权
                                post("/api/disconnect") {
                                    try {
                                        val request = call.receive<DeviceInfo>()
                                        Log.d("KtorSyncServer", "设备 [${request.deviceName}] 断开了连接")
                                        syncRepository.deleteDeviceAuth(request.deviceId)
                                        call.respond(
                                            HttpStatusCode.OK,
                                                mapOf("status" to "disconnected")
                                        )
                                    } catch (e: Exception) {
                                        Log.e("KtorSyncServer", "Route /api/disconnect error", e)
                                        call.respond(
                                            HttpStatusCode.BadRequest,
                                                mapOf("status" to "error", "message" to e.message)
                                        )
                                    }
                                }

                                get("/api/check_status/{deviceId}") {
                                    try {
                                        val deviceId =
                                            call.parameters["deviceId"]
                                                    ?: return@get call.respond(
                                                            HttpStatusCode.BadRequest
                                                        )

                                        val blocked =
                                            syncRepository.blockedDevices.firstOrNull()?.any {
                                                it.deviceId == deviceId
                                                } == true
                                        if (blocked) {
                                            call.respond(
                                                HttpStatusCode.Forbidden,
                                                    mapOf("status" to "blocked")
                                            )
                                            return@get
                                        }

                                        val authDevice =
                                            syncRepository.authorizedDevices.firstOrNull()
                                                    ?.find { it.deviceId == deviceId }
                                        if (authDevice != null && authDevice.token != null) {
                                            call.respond(
                                                HttpStatusCode.OK,
                                                    mapOf("token" to authDevice.token)
                                            )
                                            return@get
                                        }

                                        if (syncRepository.hasPendingRequest(deviceId)) {
                                            call.respond(
                                                HttpStatusCode.Accepted,
                                                    mapOf("status" to "waiting")
                                            )
                                            return@get
                                        }

                                        call.respond(
                                            HttpStatusCode.Forbidden,
                                                mapOf("status" to "rejected")
                                        )
                                    } catch (e: Exception) {
                                        Log.e("KtorSyncServer", "Route /api/check_status error", e)
                                        call.respond(
                                            HttpStatusCode.BadRequest,
                                                mapOf("status" to "error", "message" to e.message)
                                        )
                                    }
                                }

                                post("/api/sync") {
                                    try {
                                        val token =
                                            call.request
                                                    .header("Authorization")
                                                        ?.removePrefix("Bearer ")
                                        val isAuthorized =
                                            syncRepository.authorizedDevices.firstOrNull()
                                                    ?.any { it.token == token } == true

                                        if (!isAuthorized) {
                                            call.respond(
                                                HttpStatusCode.Unauthorized,
                                                    mapOf("error" to "Unauthorized device")
                                            )
                                            return@post
                                        }

                                        val item = call.receive<SyncItem>()
                                        Log.d("KtorSyncServer", "Received sync item: ${item.id}")
                                        // 基于 LWW (Last-Write-Wins) 处理冲突与覆盖
                                        syncRepository.saveOrUpdateItemFromNetwork(item)
                                        call.respond(mapOf("status" to "success"))
                                    } catch (e: Exception) {
                                        Log.e("KtorSyncServer", "Route /api/sync error", e)
                                        call.respond(
                                            mapOf("status" to "error", "message" to e.message)
                                        )
                                    }
                                }

                                // 批量同步接口：接收 List<SyncItem>，逐条 LWW 合并
                                post("/api/sync/batch") {
                                    try {
                                        val token =
                                            call.request
                                                    .header("Authorization")
                                                        ?.removePrefix("Bearer ")
                                        val isAuthorized =
                                            syncRepository.authorizedDevices.firstOrNull()
                                                    ?.any { it.token == token } == true

                                        if (!isAuthorized) {
                                            call.respond(
                                                HttpStatusCode.Unauthorized,
                                                    mapOf("error" to "Unauthorized device")
                                            )
                                            return@post
                                        }

                                        val items = call.receive<List<SyncItem>>()
                                        Log.d("KtorSyncServer", "Received batch sync: ${items.size} items")
                                        syncRepository.saveOrUpdateItemsFromNetwork(items)
                                        call.respond(mapOf("status" to "success", "count" to items.size.toString()))
                                    } catch (e: Exception) {
                                        Log.e("KtorSyncServer", "Route /api/sync/batch error", e)
                                        call.respond(
                                            mapOf("status" to "error", "message" to e.message)
                                        )
                                    }
                                }

                                // 增量拉取接口：返回 updatedAt > since 的所有条目
                                get("/api/sync/pull") {
                                    try {
                                        val token =
                                            call.request
                                                    .header("Authorization")
                                                        ?.removePrefix("Bearer ")
                                        val isAuthorized =
                                            syncRepository.authorizedDevices.firstOrNull()
                                                    ?.any { it.token == token } == true

                                        if (!isAuthorized) {
                                            call.respond(
                                                HttpStatusCode.Unauthorized,
                                                    mapOf("error" to "Unauthorized device")
                                            )
                                            return@get
                                        }

                                        val since = call.request.queryParameters["since"]?.toLongOrNull() ?: 0L
                                        val items = syncRepository.getItemsModifiedAfter(since)
                                        Log.d("KtorSyncServer", "Pull request since=$since, returning ${items.size} items")
                                        call.respond(items)
                                    } catch (e: Exception) {
                                        Log.e("KtorSyncServer", "Route /api/sync/pull error", e)
                                        call.respond(
                                            HttpStatusCode.BadRequest,
                                                mapOf("status" to "error", "message" to e.message)
                                        )
                                    }
                                }
                            }
                        }
                        .start(wait = false)

        // 自动分配的端口并注册到 NSD
        appScope.launch {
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
