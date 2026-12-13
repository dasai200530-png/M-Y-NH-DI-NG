package com.tetherlut.edit.tablet

import java.security.MessageDigest
import java.security.SecureRandom

/** PIN 6 chữ số cho màn khách trên máy tính bảng. */
object TabletPin {
    const val LENGTH = 6

    fun generate(random: SecureRandom): String {
        var limit = 1
        repeat(LENGTH) { limit *= 10 }
        val n = random.nextInt(limit)
        return n.toString().padStart(LENGTH, '0')
    }

    /** Bỏ khoảng trắng hai đầu [given], đòi đúng 6 chữ số ASCII, so sánh thời gian không đổi. */
    fun matches(expected: String, given: String): Boolean {
        val g = given.trim()
        if (g.length != LENGTH || !g.all { it in '0'..'9' }) return false
        return MessageDigest.isEqual(
            expected.toByteArray(Charsets.UTF_8),
            g.toByteArray(Charsets.UTF_8),
        )
    }
}

/** Chống đoán PIN: khóa theo IP nguồn và giới hạn toàn máy chủ. */
class PinGuard(
    private val now: () -> Long,
    private val perRemoteMax: Int = 5,
    private val lockMs: Long = 60_000,
    private val globalMax: Int = 30,
    private val globalWindowMs: Long = 60_000,
) {
    private class Entry(var count: Int = 0, var lockUntil: Long = 0L)

    private val remotes = HashMap<String, Entry>()
    private val globalFailures = ArrayDeque<Long>()

    private fun pruneGlobal(t: Long) {
        while (globalFailures.isNotEmpty() && t - globalFailures.first() >= globalWindowMs) {
            globalFailures.removeFirst()
        }
    }

    /** 0 = được thử; ngược lại số mili giây còn bị khóa. */
    @Synchronized
    fun lockedForMs(remote: String): Long {
        val t = now()
        var wait = 0L
        val e = remotes[remote]
        if (e != null && e.lockUntil > 0L) {
            if (t >= e.lockUntil) {
                remotes.remove(remote)
            } else {
                wait = e.lockUntil - t
            }
        }
        pruneGlobal(t)
        if (globalFailures.size >= globalMax) {
            val g = globalFailures.first() + globalWindowMs - t
            if (g > wait) wait = g
        }
        return wait
    }

    @Synchronized
    fun failed(remote: String) {
        val t = now()
        pruneGlobal(t)
        globalFailures.addLast(t)
        val e = remotes.getOrPut(remote) { Entry() }
        if (e.lockUntil > 0L && t >= e.lockUntil) {
            e.count = 0
            e.lockUntil = 0L
        }
        e.count++
        if (e.count >= perRemoteMax && e.lockUntil == 0L) e.lockUntil = t + lockMs
    }

    @Synchronized
    fun succeeded(remote: String) {
        remotes.remove(remote)
    }
}
