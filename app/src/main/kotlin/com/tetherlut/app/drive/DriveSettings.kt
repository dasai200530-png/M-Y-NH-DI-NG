package com.tetherlut.app.drive

import com.tetherlut.edit.AtomicFiles
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Cài đặt Drive: tự tải lên khi Lưu, số ngày giữ thư mục trước khi tự xóa (1..30). */
data class DriveSettings(val uploadOnSave: Boolean = true, val retentionDays: Int = 7) {
    fun sanitized(): DriveSettings = copy(retentionDays = retentionDays.coerceIn(MIN_DAYS, MAX_DAYS))

    companion object {
        const val MIN_DAYS = 1
        const val MAX_DAYS = 30
    }
}

/** `filesDir/drive/settings.json`, ghi nguyên tử; file thiếu/hỏng → mặc định. */
class DriveSettingsStore(private val file: File, private val log: (String) -> Unit) {
    private val lock = Any()

    fun get(): DriveSettings = synchronized(lock) { read() }

    fun update(change: (DriveSettings) -> DriveSettings): DriveSettings = synchronized(lock) {
        val next = change(read()).sanitized()
        try {
            AtomicFiles.writeText(
                file,
                buildJsonObject {
                    put("uploadOnSave", next.uploadOnSave)
                    put("retentionDays", next.retentionDays)
                }.toString(),
            )
        } catch (e: Exception) {
            log("Drive: không ghi được cài đặt: ${e.javaClass.simpleName}")
        }
        next
    }

    private fun read(): DriveSettings {
        if (!file.exists()) return DriveSettings()
        return try {
            val o = Json.parseToJsonElement(file.readText()) as JsonObject
            DriveSettings(
                uploadOnSave = o["uploadOnSave"]?.jsonPrimitive?.booleanOrNull ?: true,
                retentionDays = o["retentionDays"]?.jsonPrimitive?.intOrNull ?: 7,
            ).sanitized()
        } catch (e: Exception) {
            log("Drive: settings.json hỏng, dùng mặc định")
            DriveSettings()
        }
    }
}
