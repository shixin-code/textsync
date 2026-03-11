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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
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
    private val wifiManager = context.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager
    private var multicastLock: android.net.wifi.WifiManager.MulticastLock? = null
    private val serviceType = "_textsync._tcp"
    private val serviceName = DeviceUtils.getDeviceName(context)
    private val localDeviceId by lazy { DeviceUtils.getDeviceId(context) }

    private val _discoveredNodes = MutableStateFlow<Set<DiscoveredNode>>(emptySet())
    val discoveredNodes: StateFlow<Set<DiscoveredNode>> = _discoveredNodes.asStateFlow()

    private val _serviceRegisteredEvent = kotlinx.coroutines.flow.MutableSharedFlow<Unit>()
    val serviceRegisteredEvent = _serviceRegisteredEvent.asSharedFlow()

    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    // 解决并发解析冲突的队列
    private val resolveQueue = mutableListOf<NsdServiceInfo>()
    private var isResolving = false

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
                    Log.i(TAG, "Successfully registered service: ${NsdServiceInfo.serviceName} on port $port")
                    appScope.launch {
                        _serviceRegisteredEvent.emit(Unit)
                    }
                }

                override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    Log.e(TAG, "Registration failed for ${serviceInfo.serviceName}: $errorCode")
                    // 如果注册失败（例如之前的没清理干净），尝试异步延迟重试
                    appScope.launch {
                        delay(2000)
                        Log.d(TAG, "Attempting to re-register service after failure...")
                        registerService(port)
                    }
                }

                override fun onServiceUnregistered(arg0: NsdServiceInfo) {
                    Log.d(TAG, "Service unregistered: ${arg0.serviceName}")
                }
                override fun onUnregistrationFailed(
                    serviceInfo: NsdServiceInfo,
                    errorCode: Int
                ) {
                    Log.e(TAG, "Unregistration failed for ${serviceInfo.serviceName}: $errorCode")
                }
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
                    Log.d(TAG, "Service discovery started for type: $regType")
                }

                override fun onServiceFound(service: NsdServiceInfo) {
                    Log.d(TAG, "[onServiceFound] Name: ${service.serviceName}, Type: ${service.serviceType}")
                    // 只要包含关键字且不是本机 ID（在 handleResolvedService 中判断），就尝试解析
                    if (service.serviceType.contains("textsync")) {
                        synchronized(resolveQueue) {
                            resolveQueue.add(service)
                            processNextResolveRequest()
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

        // 获取组播锁
        acquireMulticastLock()
        // 启动心跳检测
        startHeartbeat()
    }

    private fun acquireMulticastLock() {
        if (multicastLock == null) {
            multicastLock = wifiManager.createMulticastLock("TextSyncDiscoveryLock").apply {
                setReferenceCounted(true)
            }
        }
        multicastLock?.acquire()
    }

    private fun releaseMulticastLock() {
        multicastLock?.let {
            if (it.isHeld) it.release()
        }
    }

    private fun processNextResolveRequest() {
        synchronized(resolveQueue) {
            if (isResolving || resolveQueue.isEmpty()) return
            isResolving = true
            val nextService = resolveQueue.removeAt(0)
            try {
                Log.d(TAG, "Starting resolution for: ${nextService.serviceName}")
                val listener = object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        Log.e(TAG, "Resolve failed for ${serviceInfo.serviceName}: $errorCode")
                        finishResolution()
                    }

                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        Log.d(TAG, "Successfully resolved: ${serviceInfo.serviceName}")
                        handleResolvedService(serviceInfo)
                        finishResolution()
                    }
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    nsdManager.resolveService(nextService, context.mainExecutor, listener)
                } else {
                    @Suppress("DEPRECATION")
                    nsdManager.resolveService(nextService, listener)
                }
            } catch (e: Exception) {
                Log.e(TAG, "resolveService error", e)
                finishResolution()
            }
        }
    }

    private fun finishResolution() {
        synchronized(resolveQueue) {
            isResolving = false
            processNextResolveRequest()
        }
    }

    private fun handleResolvedService(serviceInfo: NsdServiceInfo) {
        val ip = serviceInfo.host?.hostAddress
        val port = serviceInfo.port
        val name = serviceInfo.serviceName
        val remoteDeviceId = serviceInfo.attributes["deviceId"]
            ?.let { String(it, Charsets.UTF_8) }
            ?: name

        if (remoteDeviceId == localDeviceId) return

        if (ip != null) {
            _discoveredNodes.update { currentSet ->
                currentSet.filterNot { it.deviceId == remoteDeviceId }.toSet() +
                    DiscoveredNode(ip, port, name, remoteDeviceId)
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

                    val staleNodes = currentNodes.map { node ->
                        async {
                            if (!pingNode(node)) node else null
                        }
                    }.awaitAll().filterNotNull().toSet()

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
        releaseMulticastLock()
        synchronized(resolveQueue) {
            resolveQueue.clear()
            isResolving = false
        }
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
