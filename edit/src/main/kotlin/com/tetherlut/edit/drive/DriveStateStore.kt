package com.tetherlut.edit.drive

import com.tetherlut.edit.AtomicFiles
import java.io.File
import kotlinx.serialization.json.Json

/** Một tệp JSON mỗi buổi (`<sessionId>.json`) và `root.json` cho [DriveRoot]. Tệp hỏng bị bỏ qua. */
class DriveStateStore(private val dir: File) {
    private val json = Json { ignoreUnknownKeys = true }

    fun load(sessionId: String): DriveSessionState? = read(File(dir, "$sessionId.json"))

    fun save(state: DriveSessionState) {
        AtomicFiles.writeText(File(dir, "${state.sessionId}.json"), json.encodeToString(DriveSessionState.serializer(), state))
    }

    fun all(): List<DriveSessionState> =
        (dir.listFiles { f -> f.isFile && f.name.endsWith(".json") && f.name != ROOT_FILE } ?: emptyArray())
            .sortedBy { it.name }
            .mapNotNull { read(it) }

    fun loadRoot(): DriveRoot? = try {
        File(dir, ROOT_FILE).takeIf { it.isFile }?.let { json.decodeFromString(DriveRoot.serializer(), it.readText()) }
    } catch (_: Exception) {
        null
    }

    fun saveRoot(root: DriveRoot) {
        AtomicFiles.writeText(File(dir, ROOT_FILE), json.encodeToString(DriveRoot.serializer(), root))
    }

    private fun read(file: File): DriveSessionState? = try {
        if (!file.isFile) null else json.decodeFromString(DriveSessionState.serializer(), file.readText())
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val ROOT_FILE = "root.json"
    }
}
