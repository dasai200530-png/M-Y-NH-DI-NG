package com.tetherlut.edit.store

import com.tetherlut.edit.AtomicFiles
import com.tetherlut.edit.EditJson
import com.tetherlut.edit.session.Session
import java.io.File
import java.util.UUID

/** Layout: root/<id>/session.json (+ .bak), originals/, thumbs/. */
class SessionStore(private val root: File, private val log: (String) -> Unit) {
    fun sessionDir(id: String): File = File(root, id)
    fun originalsDir(id: String): File = File(sessionDir(id), "originals")

    private fun json(id: String) = File(sessionDir(id), "session.json")
    private fun bak(id: String) = File(sessionDir(id), "session.json.bak")

    fun create(name: String, nowMs: Long): Session {
        val s = Session(id = UUID.randomUUID().toString(), name = name, createdAtMs = nowMs)
        originalsDir(s.id).mkdirs()
        File(sessionDir(s.id), "thumbs").mkdirs()
        return s
    }

    fun save(s: Session) {
        val current = json(s.id)
        if (current.exists()) {
            runCatching { current.copyTo(bak(s.id), overwrite = true) }
                .onFailure { log("Không sao lưu được buổi ${s.id}: ${it.message}") }
        }
        AtomicFiles.writeText(current, EditJson.encodeToString(Session.serializer(), s))
    }

    fun load(id: String): Session? {
        for (f in listOf(json(id), bak(id))) {
            if (!f.exists()) continue
            val parsed = runCatching { EditJson.decodeFromString(Session.serializer(), f.readText()) }
            parsed.getOrNull()?.let { return it }
            log("Không đọc được ${f.name} của buổi $id: ${parsed.exceptionOrNull()?.message}")
        }
        return null
    }

    fun list(): List<Session> {
        val dirs = runCatching { root.listFiles { f -> f.isDirectory } }.getOrNull() ?: return emptyList()
        return dirs.mapNotNull { dir ->
            val s = runCatching { load(dir.name) }.getOrNull()
            if (s == null) log("Bỏ qua thư mục buổi ${dir.name}: không đọc được")
            s
        }.sortedByDescending { it.createdAtMs }
    }

    fun delete(id: String) {
        sessionDir(id).deleteRecursively()
    }
}
