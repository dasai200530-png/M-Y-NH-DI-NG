package com.tetherlut.edit.tablet

import java.util.concurrent.ConcurrentHashMap

/** Trang web tĩnh cho máy tính bảng, đọc từ classpath `/tablet/`; chỉ ba tệp được phép. */
object TabletAssets {
    private val allowed = setOf("index.html", "app.js", "app.css")
    private val cache = ConcurrentHashMap<String, ByteArray>()

    fun read(name: String): ByteArray? {
        if (name !in allowed) return null
        cache[name]?.let { return it }
        val bytes = try {
            TabletAssets::class.java.getResourceAsStream("/tablet/$name")?.use { it.readBytes() }
        } catch (e: Exception) {
            null
        } ?: return null
        cache[name] = bytes
        return bytes
    }
}
