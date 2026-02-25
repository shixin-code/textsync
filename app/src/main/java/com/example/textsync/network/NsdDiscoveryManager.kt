package com.example.textsync.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class DiscoveredNode(val ip: String, val port: Int, val name: String)

@Singleton
class NsdDiscoveryManager @Inject constructor(@ApplicationContext private val context: Context) {
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val serviceType = "_textsync._tcp."
    private val serviceName = "TextSync-${Build.MODEL}-${System.currentTimeMillis() % 1000}"

    private val _discoveredNodes = MutableStateFlow<Set<DiscoveredNode>>(emptySet())
    val discoveredNodes: StateFlow<Set<DiscoveredNode>> = _discoveredNodes.asStateFlow()

    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    // 注册本地服务，暴露给其他设备发现
    fun registerService(port: Int) {
        val serviceInfo =
                NsdServiceInfo().apply {
                    this.serviceName = this@NsdDiscoveryManager.serviceName
                    this.serviceType = this@NsdDiscoveryManager.serviceType
                    this.port = port
                }

        registrationListener =
                object : NsdManager.RegistrationListener {
                    override fun onServiceRegistered(NsdServiceInfo: NsdServiceInfo) {
                        Log.d("NsdManager", "Service registered: ${NsdServiceInfo.serviceName}")
                    }

                    override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        Log.e("NsdManager", "Registration failed: $errorCode")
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
            Log.e("NsdManager", "Register service exception", e)
        }
    }

    // 持续监听局域网内同类应用
    fun startDiscovery() {
        discoveryListener =
                object : NsdManager.DiscoveryListener {
                    override fun onDiscoveryStarted(regType: String) {
                        Log.d("NsdManager", "Service discovery started")
                    }

                    override fun onServiceFound(service: NsdServiceInfo) {
                        Log.d("NsdManager", "Service discovery success $service")
                        if (service.serviceType == serviceType) {
                            if (service.serviceName.contains("TextSync") &&
                                            service.serviceName != serviceName
                            ) {
                                try {
                                    nsdManager.resolveService(service, createResolveListener())
                                } catch (e: Exception) {
                                    Log.e("NsdManager", "Resolve failed", e)
                                }
                            }
                        }
                    }

                    override fun onServiceLost(service: NsdServiceInfo) {
                        Log.e("NsdManager", "service lost: $service")
                        _discoveredNodes.update { currentSet ->
                            currentSet.filterNot { it.name == service.serviceName }.toSet()
                        }
                    }

                    override fun onDiscoveryStopped(serviceType: String) {}
                    override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                        Log.e("NsdManager", "Discovery failed: Error code:$errorCode")
                        stopDiscovery()
                    }

                    override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
                }

        try {
            nsdManager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
        } catch (e: Exception) {
            Log.e("NsdManager", "Start discovery exception", e)
        }
    }

    private fun createResolveListener() =
            object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    Log.e("NsdManager", "Resolve failed: $errorCode")
                }

                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                    Log.d("NsdManager", "Resolve Succeeded. $serviceInfo")
                    val ip = serviceInfo.host?.hostAddress
                    val port = serviceInfo.port
                    val name = serviceInfo.serviceName

                    if (ip != null) {
                        // 确保数据不可变并且过滤同名的重复项
                        _discoveredNodes.update { currentSet ->
                            currentSet.filterNot { it.name == name }.toSet() +
                                    DiscoveredNode(ip, port, name)
                        }
                    }
                }
            }

    // 停止发现
    fun stopDiscovery() {
        try {
            discoveryListener?.let { nsdManager.stopServiceDiscovery(it) }
            discoveryListener = null
        } catch (e: Exception) {
            Log.e("NsdManager", "Stop discovery exception", e)
        }
    }

    // 注销服务
    fun stopRegistration() {
        try {
            registrationListener?.let { nsdManager.unregisterService(it) }
            registrationListener = null
        } catch (e: Exception) {
            Log.e("NsdManager", "Stop registration exception", e)
        }
    }
}
