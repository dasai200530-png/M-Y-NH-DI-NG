package com.tetherlut.edit.beauty

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Mặt nạ kéo của [SkinMasks.warp], dựng từ mặt nạ người. */
object WarpMask {
    /**
     * Bề rộng dải giảm lực bên ngoài người, theo cạnh dài lưới. Độ giãn lớn nhất của nền sát mép xấp xỉ (độ dời / dải này):
     * 3 % đủ để lực bóp tối đa của app không kéo điểm ảnh thành vệt, mà cột, cửa cách người hơn 3 % vẫn thẳng.
     */
    const val FALLOFF = 0.03f

    /** [person] 0..255 trên lưới [w] x [h]: từ 128 trở lên là người. Khoảng cách đo bằng chamfer 1 / 1,41. */
    fun from(person: ByteArray, w: Int, h: Int): ByteArray {
        val far = (w + h).toFloat()
        val d = FloatArray(w * h) { if ((person[it].toInt() and 0xFF) >= 128) 0f else far }
        for (y in 0 until h) for (x in 0 until w) relax(d, w, h, x, y, -1)
        for (y in h - 1 downTo 0) for (x in w - 1 downTo 0) relax(d, w, h, x, y, 1)
        val band = max(1f, FALLOFF * max(w, h))
        return ByteArray(w * h) { ((1f - d[it] / band).coerceIn(0f, 1f) * 255f).roundToInt().toByte() }
    }

    /** Lấy đường ngắn hơn qua bốn hàng xóm đã đi qua ([dir] = -1: trên/trái, 1: dưới/phải). */
    private fun relax(d: FloatArray, w: Int, h: Int, x: Int, y: Int, dir: Int) {
        val i = y * w + x
        var v = d[i]
        if (v == 0f) return
        if (x + dir in 0 until w) v = min(v, d[i + dir] + 1f)
        val yy = y + dir
        if (yy in 0 until h) {
            val o = yy * w + x
            v = min(v, d[o] + 1f)
            if (x > 0) v = min(v, d[o - 1] + DIAGONAL)
            if (x < w - 1) v = min(v, d[o + 1] + DIAGONAL)
        }
        d[i] = v
    }

    private const val DIAGONAL = 1.4142135f
}
