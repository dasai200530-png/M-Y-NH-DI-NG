package com.tetherlut.app.tablet

import java.util.concurrent.ConcurrentHashMap

/**
 * Bộ nhớ đệm âm có hạn dùng: một khóa vừa lỗi bị chặn trong [ttlMs] rồi được thử lại (lỗi thoáng qua như OOM
 * hay MediaStore bận không được giữ vĩnh viễn). [record] trả true chỉ ở lần đầu của khóa để log không lặp.
 */
class FailureCache(private val now: () -> Long, private val ttlMs: Long = TTL_MS) {
    private val failedAt = ConcurrentHashMap<String, Long>()
    private val logged: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun isBlocked(id: String): Boolean {
        val at = failedAt[id] ?: return false
        if (now() - at >= ttlMs) {
            failedAt.remove(id, at)
            return false
        }
        return true
    }

    /** Ghi lỗi; true nếu đây là lần đầu khóa này lỗi (nên log). */
    fun record(id: String): Boolean {
        failedAt[id] = now()
        return logged.add(id)
    }

    fun clear(id: String) {
        failedAt.remove(id)
        logged.remove(id)
    }

    fun retain(keep: (String) -> Boolean) {
        failedAt.keys.removeAll { !keep(it) }
        logged.removeAll { !keep(it) }
    }

    companion object {
        const val TTL_MS = 30_000L
    }
}
