package com.tetherlut.app.data

import com.tetherlut.edit.beauty.AnalysisStore
import com.tetherlut.edit.inpaint.PatchStore
import com.tetherlut.edit.session.Combos
import com.tetherlut.edit.session.NextLut
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.SceneRules
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.session.SessionOps
import com.tetherlut.edit.store.Cleanup
import com.tetherlut.edit.store.SessionStore
import com.tetherlut.edit.store.SettingsStore
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Nguồn duy nhất của các Buổi trong bộ nhớ. Mọi thay đổi đi qua một [Mutex] và được ghi xuống [store] ngay;
 * lỗi (kể cả `change` ném exception) chỉ được ghi log, Buổi giữ nguyên bản trước đó.
 * Lần gọi suspend đầu tiên (hoặc [load]) đọc các Buổi từ đĩa.
 */
class SessionRepository(
    private val store: SessionStore,
    private val settings: SettingsStore,
    private val clock: () -> Long,
    private val log: (String) -> Unit,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {
    private val mutex = Mutex()
    private var loaded = false

    private val publishLock = Any()
    private val _sessions = MutableStateFlow<List<Session>>(emptyList())
    val sessions: StateFlow<List<Session>> = _sessions.asStateFlow()
    private val _activeId = MutableStateFlow<String?>(null)

    /** Id Buổi đang mở (theo Cài đặt); `null` khi chưa có hoặc vừa bị xóa. Cập nhật sau khi [load] đọc đĩa. */
    val activeId: StateFlow<String?> = _activeId.asStateFlow()
    private val observed = ConcurrentHashMap<String, MutableStateFlow<Session?>>()

    fun observe(id: String): StateFlow<Session?> = synchronized(publishLock) {
        observed.getOrPut(id) { MutableStateFlow(_sessions.value.firstOrNull { it.id == id }) }.asStateFlow()
    }

    /** Đọc các Buổi từ đĩa (chỉ lần đầu). */
    suspend fun load() = locked { }

    suspend fun update(id: String, change: (Session) -> Session) = locked { updateLocked(id, change) }

    suspend fun create(name: String?): Session = locked { createLocked(name) }

    /** Thêm ảnh qua [SceneRules.addPhoto] với khoảng tách cảnh trong Cài đặt; ảnh trùng id bị bỏ qua. */
    suspend fun addPhotos(id: String, photos: List<Photo>) = locked {
        if (photos.isEmpty()) return@locked
        val gapMs = settings.get().sceneGapMinutes * 60_000L
        updateLocked(id) { s ->
            photos.fold(s) { acc, p ->
                if (p.id in acc.photos) {
                    acc
                } else {
                    val added = SceneRules.addPhoto(acc, NextLut.forIncoming(acc, p), gapMs) { UUID.randomUUID().toString() }
                    Combos.forIncoming(added, p.id)
                }
            }
        }
    }

    /** Buổi đang mở; nếu không còn (bị xóa, chưa có) thì tạo Buổi mới và đặt làm Buổi đang mở. */
    suspend fun activeSessionId(): String = locked {
        val current = settings.get().activeSessionId
        if (current != null && byId(current) != null) return@locked current
        val s = createLocked(null)
        settings.update { it.copy(activeSessionId = s.id) }
        _activeId.value = s.id
        log("Buổi đang mở không còn, tạo buổi mới ${s.id}")
        s.id
    }

    suspend fun setActive(id: String) = locked {
        if (settings.get().activeSessionId != id) settings.update { it.copy(activeSessionId = id) }
        _activeId.value = id
    }

    suspend fun delete(id: String) = locked {
        store.delete(id)
        if (settings.get().activeSessionId == id) settings.update { it.copy(activeSessionId = null) }
        if (_activeId.value == id) _activeId.value = null
        publish(_sessions.value.filter { it.id != id })
        log("Đã xóa buổi $id")
    }

    /** Xóa file gốc + mục ảnh chưa Lưu quá hạn ([Cleanup.expiredUnsaved]) ở mọi Buổi; trả về số ảnh đã xóa. */
    suspend fun cleanupExpired(): Int = locked {
        val now = clock()
        var removed = 0
        for (s in _sessions.value) {
            val expired = Cleanup.expiredUnsaved(s, now)
            if (expired.isEmpty()) continue
            val next = SessionOps.removePhotos(s, expired)
            if (!saveAndPublish(next)) continue
            val dir = store.sessionDir(s.id)
            val thumbs = File(dir, "thumbs").listFiles().orEmpty()
            val analysis = AnalysisStore(dir, log)
            val patches = PatchStore(dir, log)
            for (pid in expired) {
                patches.deletePhoto(pid)
                val p = s.photos.getValue(pid)
                if (!File(dir, p.file).delete()) log("Không xóa được ảnh gốc ${p.file} của buổi ${s.id}")
                thumbs.filter { it.name.startsWith("${pid}_") }.forEach { it.delete() }
                analysis.delete(pid)
            }
            removed += expired.size
            log("Dọn ${expired.size} ảnh chưa lưu quá hạn ở buổi ${s.id}")
        }
        removed
    }

    private suspend fun <T> locked(block: () -> T): T = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (!loaded) {
                loaded = true
                val all = try {
                    store.list()
                } catch (e: Exception) {
                    log("Không đọc được danh sách buổi: $e")
                    emptyList()
                }
                publish(all)
                _activeId.value = try {
                    settings.get().activeSessionId
                } catch (e: Exception) {
                    log("Không đọc được Buổi đang mở: ${e.javaClass.simpleName}")
                    null
                }
            }
            block()
        }
    }

    private fun byId(id: String): Session? = _sessions.value.firstOrNull { it.id == id }

    private fun updateLocked(id: String, change: (Session) -> Session) {
        val current = byId(id)
        if (current == null) {
            log("Bỏ qua thay đổi: không còn buổi $id")
            return
        }
        val next = try {
            change(current)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log("Thay đổi buổi $id lỗi, giữ nguyên: $e")
            return
        }
        if (next == current) return
        saveAndPublish(next)
    }

    private fun createLocked(name: String?): Session {
        val now = clock()
        val finalName = name?.trim()?.takeIf { it.isNotEmpty() } ?: defaultName(now)
        val s = store.create(finalName, now)
        store.save(s)
        publish(listOf(s) + _sessions.value)
        log("Tạo buổi ${s.id} \"$finalName\"")
        return s
    }

    private fun saveAndPublish(s: Session): Boolean {
        try {
            store.save(s)
        } catch (e: Exception) {
            log("Không lưu được buổi ${s.id}, giữ bản trước: $e")
            return false
        }
        publish(_sessions.value.map { if (it.id == s.id) s else it })
        return true
    }

    private fun publish(all: List<Session>) = synchronized(publishLock) {
        val sorted = all.sortedByDescending { it.createdAtMs }
        _sessions.value = sorted
        for ((id, flow) in observed) flow.value = sorted.firstOrNull { it.id == id }
    }

    private fun defaultName(nowMs: Long): String =
        "Buổi " + NAME_FORMAT.format(Instant.ofEpochMilli(nowMs).atZone(zone))

    private companion object {
        val NAME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM HH:mm")
    }
}
