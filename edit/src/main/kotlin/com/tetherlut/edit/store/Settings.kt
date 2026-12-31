package com.tetherlut.edit.store

import com.tetherlut.edit.AtomicFiles
import com.tetherlut.edit.EditJson
import com.tetherlut.edit.logo.ExportCrop
import com.tetherlut.edit.logo.LogoPosition
import java.io.File
import kotlinx.serialization.Serializable

/** In logo / chữ ký lên ảnh Lưu. [fileHash] = 16 ký tự đầu SHA-256 của `logo.png` (null = chưa chọn logo). */
@Serializable
data class LogoSettings(
    val onSave: Boolean = false,
    val onClient: Boolean = true,
    val position: LogoPosition = LogoPosition.BOTTOM_RIGHT,
    val sizePct: Int = 18,
    val opacityPct: Int = 85,
    val marginPct: Int = 3,
    val fileHash: String? = null,
    /** Khung cắt khi Lưu ảnh (không áp cho ảnh ghép). */
    val crop: ExportCrop = ExportCrop.ORIGINAL,
)

@Serializable
data class Settings(
    val sceneGapMinutes: Int = 10,
    val activeSessionId: String? = null,
    val logo: LogoSettings = LogoSettings(),
)

class SettingsStore(private val file: File) {
    fun get(): Settings {
        val s = runCatching { EditJson.decodeFromString(Settings.serializer(), file.readText()) }
            .getOrDefault(Settings())
        return clamp(s)
    }

    fun update(change: (Settings) -> Settings) {
        val next = change(get())
        AtomicFiles.writeText(file, EditJson.encodeToString(Settings.serializer(), clamp(next)))
    }

    private fun clamp(s: Settings): Settings = s.copy(
        sceneGapMinutes = s.sceneGapMinutes.coerceIn(1, 120),
        logo = s.logo.copy(
            sizePct = s.logo.sizePct.coerceIn(5, 50),
            opacityPct = s.logo.opacityPct.coerceIn(10, 100),
            marginPct = s.logo.marginPct.coerceIn(0, 15),
        ),
    )
}
