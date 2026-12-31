package com.tetherlut.app.tablet

import com.tetherlut.edit.AtomicFiles
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Cài đặt màn khách. Mật khẩu Wi-Fi không nằm ở đây (xem `TetherApp.wifiSecret`). */
data class TabletSettings(val hideFlagged: Boolean = true, val wifiSsid: String = "") {
    fun sanitized(): TabletSettings = copy(wifiSsid = wifiSsid.trim())
}

/** `filesDir/tablet/settings.json`, ghi nguyên tử; tệp thiếu/hỏng → mặc định. */
class TabletSettingsStore(private val file: File, private val log: (String) -> Unit) {
    private val lock = Any()
    private val _flow = MutableStateFlow(TabletSettings())

    @Volatile private var loaded = false

    /** Bản trong bộ nhớ; giao diện chỉ đọc cái này, không đọc đĩa. */
    val flow: StateFlow<TabletSettings> = _flow.asStateFlow()

    /** Đọc đĩa (chặn: chỉ gọi trên IO) và cập nhật [flow]. */
    fun load(): TabletSettings = synchronized(lock) { read().also { _flow.value = it; loaded = true } }

    /** Nạp một lần nếu chưa nạp (gọi trên IO). */
    fun ensureLoaded() {
        if (!loaded) load()
    }

    /** Gọi trên IO. */
    fun update(change: (TabletSettings) -> TabletSettings): TabletSettings = synchronized(lock) {
        val base = if (loaded) _flow.value else read()
        val next = change(base).sanitized()
        _flow.value = next
        loaded = true
        try {
            AtomicFiles.writeText(
                file,
                buildJsonObject {
                    put("hideFlagged", next.hideFlagged)
                    put("wifiSsid", next.wifiSsid)
                }.toString(),
            )
        } catch (e: Exception) {
            log("Màn khách: không ghi được cài đặt: ${e.javaClass.simpleName}")
        }
        next
    }

    private fun read(): TabletSettings {
        if (!file.exists()) return TabletSettings()
        return try {
            val o = Json.parseToJsonElement(file.readText()) as JsonObject
            TabletSettings(
                hideFlagged = o["hideFlagged"]?.jsonPrimitive?.booleanOrNull ?: true,
                wifiSsid = o["wifiSsid"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            ).sanitized()
        } catch (e: Exception) {
            log("Màn khách: settings.json hỏng, dùng mặc định")
            TabletSettings()
        }
    }
}
