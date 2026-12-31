package com.tetherlut.edit.film

import kotlin.math.roundToLong

/** Chỗ đang xem của phim rơi vào clip thứ [index], tại [sourceMs] của tệp gốc. */
data class FilmSpot(val index: Int, val sourceMs: Long)

/** Các phép dựng phim: thuần, không đổi gì thì trả lại đúng đối tượng cũ. */
object FilmOps {
    /** Đoạn ngắn nhất, tính theo thời gian phát. */
    const val MIN_PLAY_MS = 300L
    val SPEEDS = listOf(0.25f, 0.5f, 1f, 1.5f, 2f)

    fun startOf(p: FilmProject, index: Int): Long = p.clips.take(index).sumOf { it.playMs }

    /** Clip đang ở [ms]; đúng ranh giới thì thuộc clip sau, quá cuối thì là khung cuối cùng. */
    fun at(p: FilmProject, ms: Long): FilmSpot? {
        if (p.clips.isEmpty()) return null
        var start = 0L
        for ((i, c) in p.clips.withIndex()) {
            val end = start + c.playMs
            if (ms < end) return FilmSpot(i, sourceAt(c, ms.coerceAtLeast(0) - start))
            start = end
        }
        return FilmSpot(p.clips.lastIndex, p.clips.last().outMs)
    }

    /** Chỗ trong phim của khung [sourceMs] thuộc clip [index]. */
    fun timeOf(p: FilmProject, index: Int, sourceMs: Long): Long {
        val c = p.clips.getOrNull(index) ?: return 0
        return startOf(p, index) + ((sourceMs.coerceIn(c.inMs, c.outMs) - c.inMs) / c.speed.toDouble()).roundToLong()
    }

    private fun sourceAt(c: FilmClip, offsetMs: Long): Long =
        (c.inMs + (offsetMs * c.speed.toDouble()).roundToLong()).coerceIn(c.inMs, c.outMs)

    fun edit(p: FilmProject, id: String, f: (FilmClip) -> FilmClip): FilmProject {
        val i = p.clips.indexOfFirst { it.id == id }
        if (i < 0) return p
        val next = f(p.clips[i])
        return if (next == p.clips[i]) p else p.copy(clips = p.clips.toMutableList().also { it[i] = next })
    }

    fun add(p: FilmProject, more: List<FilmClip>): FilmProject {
        val have = p.clips.map { it.id }.toSet()
        val fresh = more.filter { it.id !in have }.take((FilmRules.MAX_CLIPS - p.clips.size).coerceAtLeast(0))
        return if (fresh.isEmpty()) p else p.copy(clips = p.clips + fresh)
    }

    fun remove(p: FilmProject, id: String): FilmProject =
        if (p.clips.none { it.id == id }) p else p.copy(clips = p.clips.filter { it.id != id })

    /** Dời clip [by] chỗ (âm = về trước). */
    fun move(p: FilmProject, id: String, by: Int): FilmProject {
        val from = p.clips.indexOfFirst { it.id == id }
        if (from < 0) return p
        val to = (from + by).coerceIn(p.clips.indices)
        if (to == from) return p
        return p.copy(clips = p.clips.toMutableList().also { it.add(to, it.removeAt(from)) })
    }

    /** Đoạn gốc ngắn nhất được giữ của clip này. */
    fun minCutMs(c: FilmClip): Long = (MIN_PLAY_MS * c.speed.toDouble()).roundToLong().coerceAtMost(c.durationMs)

    /** Chọn lại đầu và cuối; đầu nào đang bị kéo thì dừng lại ở mức ngắn nhất, không đẩy đầu kia đi. */
    fun trim(p: FilmProject, id: String, inMs: Long, outMs: Long): FilmProject = edit(p, id) { c ->
        val min = minCutMs(c)
        var a = inMs.coerceIn(0, c.durationMs - min)
        var b = outMs.coerceIn(min, c.durationMs)
        if (b - a < min) {
            if (inMs != c.inMs) a = (b - min).coerceAtLeast(0)
            b = a + min.coerceAtLeast(b - a)
        }
        c.copy(inMs = a, outMs = b)
    }

    fun setSpeed(p: FilmProject, id: String, speed: Float): FilmProject = edit(p, id) { c ->
        val next = c.copy(speed = speed)
        // Phát nhanh hơn có thể làm đoạn ngắn dưới mức tối thiểu: nới cuối ra, hết clip thì nới đầu.
        val min = minCutMs(next)
        if (next.cutMs >= min) return@edit next
        val b = (next.inMs + min).coerceAtMost(c.durationMs)
        next.copy(inMs = (b - min).coerceAtLeast(0), outMs = b)
    }

    /** Tách clip đang ở [ms] làm hai; null khi chỗ đó sát mép quá hoặc phim đã đủ số đoạn. [newId] = id của nửa sau. */
    fun split(p: FilmProject, ms: Long, newId: String): FilmProject? {
        val spot = at(p, ms) ?: return null
        val c = p.clips[spot.index]
        val min = minCutMs(c)
        if (p.clips.size >= FilmRules.MAX_CLIPS || spot.sourceMs - c.inMs < min || c.outMs - spot.sourceMs < min) return null
        val halves = listOf(c.copy(outMs = spot.sourceMs), c.copy(id = newId, inMs = spot.sourceMs))
        return p.copy(clips = p.clips.take(spot.index) + halves + p.clips.drop(spot.index + 1))
    }
}

/** Giới hạn của phim và câu báo cho người dùng. */
object FilmRules {
    const val MAX_CLIPS = 60
    const val MAX_TOTAL_MS = 5 * 60_000L
    const val FPS = 30
    const val VIDEO_BITRATE = 12_000_000
    const val AUDIO_BITRATE = 192_000
    private const val SPACE_MARGIN = 80_000_000L

    /** Lý do chưa tạo được phim; null = được. */
    fun problem(p: FilmProject): String? = when {
        p.clips.isEmpty() -> "Thêm ít nhất một clip"
        p.totalMs > MAX_TOTAL_MS -> "Phim dài ${clock(p.totalMs)}, tối đa ${clock(MAX_TOTAL_MS)}. Cắt bớt hoặc tách làm hai phim."
        else -> null
    }

    fun estimatedBytes(totalMs: Long): Long = totalMs * (VIDEO_BITRATE + AUDIO_BITRATE) / 8000

    /** Cần chỗ cho tệp tạm và bản trong thư viện. */
    fun spaceProblem(usableBytes: Long, totalMs: Long): String? {
        val need = 2 * estimatedBytes(totalMs) + SPACE_MARGIN
        return if (usableBytes < need) "Bộ nhớ trống không đủ: cần khoảng ${need / 1_000_000} MB để dựng phim này" else null
    }

    /** Phải bỏ bớt khung hình của clip này để ra [FPS]; không rõ tốc độ gốc thì cứ bỏ cho chắc. */
    fun dropsFrames(c: FilmClip): Boolean = c.fps == null || c.fps * c.speed > FPS + 1

    /** Báo trước khi làm chậm một clip quay ít khung hình. */
    fun slowNote(c: FilmClip): String? {
        val fps = c.fps ?: return null
        if (c.speed >= 1f || fps * c.speed >= 23f) return null
        return "Clip này quay ${fps.toInt()} hình/giây, làm chậm sẽ bị giật. Muốn mượt thì quay 100 hoặc 120 hình/giây."
    }

    /** "1:05" hoặc "0:07". */
    fun clock(ms: Long): String {
        val s = (ms + 500) / 1000
        return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
    }
}
