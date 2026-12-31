package com.tetherlut.app.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Loại mạng mặc định, để thanh trạng thái hiện Wi-Fi / 4G. */
enum class NetKind { NONE, WIFI, CELL, OTHER }

/** `online` = mạng mặc định có INTERNET và đã được xác thực (VALIDATED). */
class NetworkMonitor(context: Context) {
    private val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    private val _online = MutableStateFlow(false)
    val online: StateFlow<Boolean> = _online.asStateFlow()
    private val _kind = MutableStateFlow(NetKind.NONE)
    val kind: StateFlow<NetKind> = _kind.asStateFlow()

    init {
        try {
            onCaps(cm?.getNetworkCapabilities(cm.activeNetwork))
            cm?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    onCaps(caps)
                }

                override fun onLost(network: Network) {
                    _online.value = false
                    _kind.value = NetKind.NONE
                }
            })
        } catch (e: SecurityException) {
            _online.value = false
        }
    }

    private fun onCaps(caps: NetworkCapabilities?) {
        _online.value = isOnline(caps)
        _kind.value = when {
            caps == null -> NetKind.NONE
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetKind.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetKind.CELL
            else -> NetKind.OTHER
        }
    }

    private fun isOnline(caps: NetworkCapabilities?): Boolean =
        caps != null &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}
