package com.freeme.textsync.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import com.freeme.textsync.di.ApplicationScope
import com.freeme.textsync.utils.DeviceUtils
import dagger.hilt.android.qualifiers.ApplicationContext
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class DiscoveredNode(val ip: String, val port: Int, val name: String, val deviceId: String)

@Singleton
class NsdDiscoveryManager @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationScope private val appScope: CoroutineScope
) {
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val serviceType = "_textsync._tcp."
    private val serviceName = DeviceUtils.getDeviceName()
    private val localDeviceId by lazy { DeviceUtils.getDeviceId(context) }

    private val _discoveredNodes = MutableStateFlow<Set<DiscoveredNode>>(emptySet())
    val discoveredNodes: StateFlow<Set<DiscoveredNode>> = _discoveredNodes.asStateFlow()

    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    // 心跳检测相关
    private var heartbeatJob: Job? = null
    private val pingClient = HttpClient(CIO) {
        install(HttpTimeout) {
            requestTimeoutMillis = 3000
            connectTimeoutMillis = 2000
        }
    }

    companion object {
        private const val HEARTBEAT_INTERVAL_MS = 30_000L  // 每 30 秒检测一次
        private const val TAG = "NsdManager"
    }

    // 注册本地服务，暴露给其他设备发现
    fun registerService(port: Int) {
        val serviceInfo =
            NsdServiceInfo().apply {
                this.serviceName = this@NsdDiscoveryManager.serviceName
                this.serviceType = this@NsdDiscoveryManager.serviceType
                this.port = port
                // 通过 TXT 记录广播唯一设备 ID
                setAttribute("deviceId", localDeviceId)
            }

        registrationListener =
            object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(NsdServiceInfo: NsdServiceInfo) {
                    Log.d(TAG, "Service registered: ${NsdServiceInfo.serviceName}")
                }

                override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    Log.e(TAG, "Registration failed: $errorCode")
                }

                override fun onServiceUnregistered(arg0: NsdServiceInfo) {}
                override fun onUnregistrationFailed(
                    serviceInfo: NsdServiceInfo,
                    errorCode: Int
                ) {}
            }

        try {
            nsdManager.registerService(
                serviceInfo,
                NsdManager.PROTOCOL_DNS_SD,
                registrationListener
            )
        } catch (e: Exception) {
            Log.e(TAG, "Register service exception", e)
        }
    }

    // 持续监听局域网内同类应用
    fun startDiscovery() {
        discoveryListener =
            object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {
                    Log.d(TAG, "Service discovery started")
                }

                override fun onServiceFound(service: NsdServiceInfo) {
                    Log.d(TAG, "Service discovery success $service")
                    if (service.serviceType == serviceType) {
                        // 基于服务名做初步过滤（排除自身广播的服务）
                        if (service.serviceName != serviceName) {
                            try {
                                nsdManager.resolveService(service, createResolveListener())
                            } catch (e: Exception) {
                                Log.e(TAG, "Resolve failed", e)
                            }
                        }
                    }
                }

                override fun onServiceLost(service: NsdServiceInfo) {
                    Log.e(TAG, "service lost: $service")
                    // 按服务名移除（丢失时无法获取 TXT 属性）
                    _discoveredNodes.update { currentSet ->
                        currentSet.filterNot { it.name == service.serviceName }.toSet()
                    }
                }

                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    Log.e(TAG, "Discovery failed: Error code:$errorCode")
                    stopDiscovery()
                }

                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            }

        try {
            nsdManager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
        } catch (e: Exception) {
            Log.e(TAG, "Start discovery exception", e)
        }

        // 启动心跳检测
        startHeartbeat()
    }

    private fun createResolveListener() =
        object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Log.e(TAG, "Resolve failed: $errorCode")
            }

            override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                Log.d(TAG, "Resolve Succeeded. $serviceInfo")
                val ip = serviceInfo.host?.hostAddress
                val port = serviceInfo.port
                val name = serviceInfo.serviceName
                // 从 TXT 记录中提取唯一设备 ID
                val remoteDeviceId = serviceInfo.attributes["deviceId"]
                    ?.let { String(it, Charsets.UTF_8) }
                    ?: name  // 兼容旧版本：如果对方没有广播 deviceId，回退到使用 name

                // 过滤掉本机自身
                if (remoteDeviceId == localDeviceId) {
                    Log.d(TAG, "忽略本机服务: $name")
                    return
                }

                if (ip != null) {
                    // 使用 deviceId 进行去重，确保同一物理设备只保留最新记录
                    _discoveredNodes.update { currentSet ->
                        currentSet.filterNot { it.deviceId == remoteDeviceId }.toSet() +
                            DiscoveredNode(ip, port, name, remoteDeviceId)
                    }
                }
            }
        }

    // ==================== 心跳检测 ====================

    /** 启动定期心跳检测，移除无响应的幽灵节点 */
    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = appScope.launch {
            // 首次等待一个周期再开始检测，给节点发现留出时间
            delay(HEARTBEAT_INTERVAL_MS)
            while (isActive) {
                val currentNodes = _discoveredNodes.value
                if (currentNodes.isNotEmpty()) {
                    Log.d(TAG, "心跳检测开始，当前 ${currentNodes.size} 个节点")
                    val staleNodes = mutableSetOf<DiscoveredNode>()

                    currentNodes.forEach { node ->
                        if (!pingNode(node)) {
                            staleNodes.add(node)
                        }
                    }

                    if (staleNodes.isNotEmpty()) {
                        Log.w(TAG, "心跳超时，移除 ${staleNodes.size} 个无响应节点: ${staleNodes.map { it.name }}")
                        _discoveredNodes.update { current ->
                            current - staleNodes
                        }
                    }
                }
                delay(HEARTBEAT_INTERVAL_MS)
            }
        }
    }

    /** 停止心跳检测 */
    private fun stopHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = null
    }

    /** Ping 单个节点，返回是否存活 */
    private suspend fun pingNode(node: DiscoveredNode): Boolean {
        return try {
            val response = pingClient.get("http://${node.ip}:${node.port}/api/ping")
            response.status.value == 200
        } catch (e: Exception) {
            Log.d(TAG, "Ping [${node.name}] 失败: ${e.message}")
            false
        }
    }

    // ==================== 生命周期管理 ====================

    // 停止发现
    fun stopDiscovery() {
        stopHeartbeat()
        try {
            discoveryListener?.let { nsdManager.stopServiceDiscovery(it) }
            discoveryListener = null
        } catch (e: Exception) {
            Log.e(TAG, "Stop discovery exception", e)
        }
    }

    // 注销服务
    fun stopRegistration() {
        try {
            registrationListener?.let { nsdManager.unregisterService(it) }
            registrationListener = null
        } catch (e: Exception) {
            Log.e(TAG, "Stop registration exception", e)
        }
    }

    /** WiFi 断开时清理所有已发现节点（避免残留幽灵节点） */
    fun clearDiscoveredNodes() {
        Log.d(TAG, "清理所有已发现节点")
        _discoveredNodes.value = emptySet()
    }
}
