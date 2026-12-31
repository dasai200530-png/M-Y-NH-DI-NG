package com.tetherlut.app.remote

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import java.net.Socket

/** Các cách mở socket tới điện thoại kia, thử lần lượt. */
object WifiSockets {
    /**
     * Wi-Fi hay điểm phát sóng không có Internet thì Android đẩy kết nối thường ra 4G, nên phải mở socket ngay trên mạng
     * Wi-Fi. Cách thường để cuối, cho lúc chính máy này là máy phát sóng.
     */
    fun openers(context: Context): List<() -> Socket> {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION") // chưa có cách đồng bộ nào khác để liệt kê mạng
        val wifi = cm?.allNetworks.orEmpty().filter {
            cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
        return wifi.map { n -> { n.socketFactory.createSocket() } } + { Socket() }
    }

    /** Tên máy để máy kia hiện, ví dụ "S24 Ultra của Lan"; không có thì dùng tên kiểu máy. */
    fun deviceName(context: Context): String =
        Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() } ?: Build.MODEL
}
