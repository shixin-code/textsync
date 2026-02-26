package com.freeme.textsync.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.net.NetworkInterface
import java.util.Collections

/** 监听设备网络连接状态变化。 当 WiFi 断开后重连时，通知上层自动重启 NSD 与 Server。 */
@Singleton
class NetworkConnectivityObserver
@Inject
constructor(@ApplicationContext private val context: Context) {

    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _localIp = MutableStateFlow<String?>(null)
    val localIp: StateFlow<String?> = _localIp.asStateFlow()

    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    fun startObserving() {
        // 先判断当前状态
        _isConnected.value = checkCurrentConnectivity()

        val request =
            NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                        .build()

        networkCallback =
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    Log.d("ConnectivityObserver", "WiFi 网络已连接")
                        _isConnected.value = true
                        _localIp.value = getLocalIpAddress()
                    }

                    override fun onLost(network: Network) {
                        Log.w("ConnectivityObserver", "WiFi 网络已断开")
                        _isConnected.value = false
                        _localIp.value = null
                    }

                    override fun onCapabilitiesChanged(
                        network: Network,
                            networkCapabilities: NetworkCapabilities
                    ) {
                        val hasWifi =
                            networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                        _isConnected.value = hasWifi
                    }
                }

        try {
            connectivityManager.registerNetworkCallback(request, networkCallback!!)
        } catch (e: Exception) {
            Log.e("ConnectivityObserver", "注册网络回调失败", e)
        }
    }

    fun stopObserving() {
        try {
            networkCallback?.let { connectivityManager.unregisterNetworkCallback(it) }
            networkCallback = null
        } catch (e: Exception) {
            Log.e("ConnectivityObserver", "注销网络回调失败", e)
        }
    }

    private fun checkCurrentConnectivity(): Boolean {
        val activeNetwork = connectivityManager.activeNetwork ?: return false
        val caps = connectivityManager.getNetworkCapabilities(activeNetwork) ?: return false
        val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        if (isWifi) {
            _localIp.value = getLocalIpAddress()
        }
        return isWifi
    }

    private fun getLocalIpAddress(): String? {
        try {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
            for (intf in interfaces) {
                val addrs = Collections.list(intf.inetAddresses)
                for (addr in addrs) {
                    if (!addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                        val sAddr = addr.hostAddress ?: ""
                        val isIPv4 = sAddr.indexOf(':') < 0
                        if (isIPv4 && sAddr.isNotEmpty()) return sAddr
                    }
                }
            }
        } catch (ex: Exception) {
            Log.e("ConnectivityObserver", "Get local IP failed", ex)
        }
        return null
    }
}
