package com.tetherlut.edit.store

import com.tetherlut.edit.AtomicFiles
import com.tetherlut.edit.EditJson
import java.io.File
import kotlinx.serialization.Serializable

@Serializable
data class Settings(val sceneGapMinutes: Int = 10, val activeSessionId: String? = null)

class SettingsStore(private val file: File) {
    fun get(): Settings {
        val s = runCatching { EditJson.decodeFromString(Settings.serializer(), file.readText()) }
            .getOrDefault(Settings())
        return s.copy(sceneGapMinutes = s.sceneGapMinutes.coerceIn(1, 120))
    }

    fun update(change: (Settings) -> Settings) {
        val next = change(get())
        val clamped = next.copy(sceneGapMinutes = next.sceneGapMinutes.coerceIn(1, 120))
        AtomicFiles.writeText(file, EditJson.encodeToString(Settings.serializer(), clamped))
    }
}
