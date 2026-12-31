package com.tetherlut.edit.tablet

/** Nội dung QR Wi-Fi chuẩn (`WIFI:T:WPA;S:...;P:...;;`). */
object WifiQr {
    private fun esc(s: String): String {
        val sb = StringBuilder(s.length + 4)
        for (c in s) {
            if (c == '\\' || c == ';' || c == ',' || c == ':' || c == '"') sb.append('\\')
            sb.append(c)
        }
        return sb.toString()
    }

    fun payload(ssid: String, password: String?): String {
        require(ssid.isNotBlank()) { "Tên Wi-Fi không được rỗng" }
        return if (password.isNullOrEmpty()) {
            "WIFI:T:nopass;S:${esc(ssid)};;"
        } else {
            "WIFI:T:WPA;S:${esc(ssid)};P:${esc(password)};;"
        }
    }
}
