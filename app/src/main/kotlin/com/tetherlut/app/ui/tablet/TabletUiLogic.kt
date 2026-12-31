package com.tetherlut.app.ui.tablet

import com.tetherlut.app.tablet.TabletServerState
import com.tetherlut.edit.tablet.WifiQr

/** Logic thuần của màn "Màn khách" (kiểm thử được không cần Android). */
object TabletUiLogic {
    private const val MAX_SSID_BYTES = 32
    private const val MIN_PASSWORD = 8
    private const val MAX_PASSWORD = 63

    fun ssidError(ssid: String): String? =
        if (ssid.trim().toByteArray(Charsets.UTF_8).size > MAX_SSID_BYTES) "Tên Wi-Fi tối đa 32 byte" else null

    /** Rỗng = mạng mở. */
    fun passwordError(pw: String): String? =
        if (pw.isEmpty() || pw.length in MIN_PASSWORD..MAX_PASSWORD) null else "Mật khẩu Wi-Fi phải 8–63 ký tự"

    /** Nội dung QR Wi-Fi; null khi chưa có tên hợp lệ, mật khẩu sai độ dài hoặc mật khẩu chưa đọc xong (null). */
    fun wifiQrText(ssid: String, password: String?): String? {
        if (password == null) return null
        val name = ssid.trim()
        if (name.isEmpty() || ssidError(name) != null) return null
        if (passwordError(password) != null) return null
        return WifiQr.payload(name, password)
    }

    fun statusLine(state: TabletServerState, clients: Int): String = when (state) {
        TabletServerState.Off -> "Màn khách đang tắt"
        TabletServerState.NoNetwork -> "Chưa có mạng nội bộ – bật Điểm phát Wi-Fi hoặc nối Wi-Fi"
        is TabletServerState.Running ->
            if (clients <= 0) "Đang chờ máy tính bảng nối vào" else "$clients máy tính bảng đang nối"
        is TabletServerState.Failed -> state.reasonVi
    }

    fun selectionLine(count: Int): String? = if (count <= 0) null else "Khách đang chọn $count ảnh"
}
