package com.tetherlut.edit.film

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/** Một lượt phát của bài nhạc: lấy [lengthMs] từ [startMs] của tệp, đặt ở [offsetMs] của phim. */
data class MusicPass(val startMs: Long, val lengthMs: Long, val offsetMs: Long)

object FilmSound {
    private const val MIN_PASS_MS = 1_000L
    private const val FADE_IN_MS = 300L
    private const val FADE_OUT_MS = 2_000L

    /** Phủ kín phim dài [totalMs]: nhạc ngắn hơn thì phát lại từ đầu bài. */
    fun passes(fileMs: Long, startMs: Long, totalMs: Long): List<MusicPass> {
        if (fileMs < MIN_PASS_MS || totalMs <= 0) return emptyList()
        val out = ArrayList<MusicPass>()
        var from = startMs.coerceIn(0, fileMs - MIN_PASS_MS)
        var at = 0L
        while (at < totalMs) {
            val n = minOf(fileMs - from, totalMs - at)
            out += MusicPass(from, n, at)
            at += n
            from = 0
        }
        return out
    }

    /** Độ to của nhạc tại [ms] của phim: vào êm khi bắt đầu giữa bài, nhỏ dần ở cuối phim. */
    fun musicGain(ms: Double, totalMs: Long, startsInside: Boolean, volume: Float): Float {
        var g = 1.0
        if (startsInside) g = minOf(g, ms / FADE_IN_MS)
        g = minOf(g, (totalMs - ms) / minOf(FADE_OUT_MS, totalMs / 4).coerceAtLeast(1))
        return (g.coerceIn(0.0, 1.0) * volume).toFloat()
    }

    /** Nhân độ to vào PCM 16 bit của máy; [gain] nhận số thứ tự mẫu theo thời gian (mọi kênh cùng một mức). */
    fun applyGain(input: ByteBuffer, output: ByteBuffer, channels: Int, firstFrame: Long, gain: (Long) -> Float) {
        val b = output.order(ByteOrder.nativeOrder())
        input.order(ByteOrder.nativeOrder())
        var frame = firstFrame
        while (input.remaining() >= 2 * channels) {
            val g = gain(frame++)
            for (c in 0 until channels) {
                val v = (input.getShort() * g).roundToInt()
                b.putShort(v.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
            }
        }
    }
}

/**
 * Âm thanh không nén trong clip của máy ảnh (Sony XAVC S ghi PCM 16 bit big-endian) → PCM 16 bit little-endian mà bộ dựng
 * phim cần. Bộ giải mã của điện thoại không đảo thứ tự byte, dùng thẳng thì chỉ nghe tiếng rè.
 */
enum class PcmKind(val bytes: Int) {
    U8(1), S16LE(2), S16BE(2), S24LE(3), S24BE(3), S32LE(4), S32BE(4), F32LE(4);

    /** Đọc hết các mẫu trọn vẹn còn lại trong [input] và ghi vào [output] (little-endian). */
    fun to16(input: ByteBuffer, output: ByteBuffer) {
        output.order(ByteOrder.LITTLE_ENDIAN)
        while (input.remaining() >= bytes) {
            val p = input.position()
            fun b(i: Int) = input.get(p + i).toInt() and 0xFF
            val v = when (this) {
                U8 -> (b(0) - 128) shl 8
                S16LE -> (b(1) shl 8) or b(0)
                S16BE -> (b(0) shl 8) or b(1)
                S24LE -> (b(2) shl 8) or b(1)
                S24BE -> (b(0) shl 8) or b(1)
                S32LE -> (b(3) shl 8) or b(2)
                S32BE -> (b(0) shl 8) or b(1)
                F32LE -> {
                    val f = Float.fromBits((b(3) shl 24) or (b(2) shl 16) or (b(1) shl 8) or b(0))
                    (f.coerceIn(-1f, 1f) * 32767f).roundToInt()
                }
            }
            output.putShort(v.toShort())
            input.position(p + bytes)
        }
        input.position(input.limit())
    }
}
