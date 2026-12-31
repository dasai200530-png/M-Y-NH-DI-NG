package com.tetherlut.edit.inpaint

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/** Hình chữ nhật nguyên: [left, right) x [top, bottom). */
data class IntRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

object InpaintRegion {
    const val MAX_WORK_SIDE = 2048
    const val FEATHER_PX = 3

    /** Vùng vá nở thêm 0,4 % cạnh dài vùng làm việc (ít nhất 2 px) để ăn hết viền/bóng mờ quanh vật cần xóa. */
    const val GROW_FRACTION = 0.004f

    /** Số điểm ảnh nở vùng vá cho vùng làm việc [w]x[h]. */
    fun growPx(w: Int, h: Int): Int = max(2, (GROW_FRACTION * max(w, h)).roundToInt())

    /** Mặt nạ [mask] ([w]x[h], khác 0 = xóa) nở thêm [r] điểm ảnh (hình vuông), trả mảng mới. */
    fun grow(mask: ByteArray, w: Int, h: Int, r: Int): ByteArray {
        if (r <= 0) return mask.copyOf()
        val a = FloatArray(w * h) { if (mask[it].toInt() != 0) 1f else 0f }
        val d = dilate(a, w, h, r)
        return ByteArray(w * h) { if (d[it] > 0f) -1 else 0 }
    }

    /** Khung bao mặt nạ nới thêm `max(32, 0.5 × cạnh lớn)`, kẹp trong ảnh. */
    fun workRect(maskBounds: IntRect, w: Int, h: Int): IntRect {
        val margin = max(32, ceil(0.5f * max(maskBounds.width, maskBounds.height)).toInt())
        return IntRect(
            (maskBounds.left - margin).coerceIn(0, w),
            (maskBounds.top - margin).coerceIn(0, h),
            (maskBounds.right + margin).coerceIn(0, w),
            (maskBounds.bottom + margin).coerceIn(0, h),
        )
    }

    /** Hệ số thu nhỏ để cạnh dài vùng làm việc không vượt [maxSide] (mặc định 2048; 1 nếu không cần). */
    fun workScale(rect: IntRect, maxSide: Int = MAX_WORK_SIDE): Float {
        val side = max(rect.width, rect.height)
        return if (side > maxSide) maxSide.toFloat() / side else 1f
    }

    /**
     * Mảnh để lưu: màu đã vá, alpha = mặt nạ làm mềm 3 px (nở mặt nạ 3 px rồi làm mờ hộp bán kính 3,
     * nên bên trong vùng xóa alpha luôn bằng 1).
     */
    fun toPatch(inpainted: IntArray, mask: ByteArray, w: Int, h: Int): IntArray {
        val r = FEATHER_PX
        var cur = FloatArray(w * h) { if (mask[it].toInt() != 0) 1f else 0f }
        cur = dilate(cur, w, h, r)
        cur = boxBlur(cur, w, h, r)
        return IntArray(w * h) { i ->
            val a = (cur[i] * 255f + 0.5f).toInt().coerceIn(0, 255)
            (a shl 24) or (inpainted[i] and 0xFFFFFF)
        }
    }

    private fun dilate(a: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val tmp = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var m = 0f
            for (k in max(0, x - r)..minOf(w - 1, x + r)) m = max(m, a[y * w + k])
            tmp[y * w + x] = m
        }
        val out = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var m = 0f
            for (k in max(0, y - r)..minOf(h - 1, y + r)) m = max(m, tmp[k * w + x])
            out[y * w + x] = m
        }
        return out
    }

    private fun boxBlur(a: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val n = (2 * r + 1).toFloat()
        val tmp = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var s = 0f
            for (k in x - r..x + r) s += a[y * w + k.coerceIn(0, w - 1)]
            tmp[y * w + x] = s / n
        }
        val out = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var s = 0f
            for (k in y - r..y + r) s += tmp[k.coerceIn(0, h - 1) * w + x]
            out[y * w + x] = s / n
        }
        return out
    }
}
