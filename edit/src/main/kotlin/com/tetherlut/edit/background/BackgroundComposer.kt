package com.tetherlut.edit.background

import com.tetherlut.edit.beauty.PersonMask
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Dựng mảnh "đổi nền": nền (chuyển màu hoặc ảnh) đặt sau người, alpha = 1 − mặt nạ người. */
object BackgroundComposer {
    private val SHIFTS = intArrayOf(24, 16, 8, 0)

    private const val MAX_SIDE = 4096
    private const val MAX_PIXELS = 16_777_216L
    private const val BLUR_RADIUS = 2
    private const val EMPTY_FRACTION = 0.005

    /** Cỡ mảnh: giữ tỉ lệ, cạnh dài ≤ 4096 và w·h ≤ 16 777 216 (không phóng to). */
    fun patchSize(w: Int, h: Int): Pair<Int, Int> {
        require(w > 0 && h > 0) { "bad size" }
        val scale = minOf(1.0, MAX_SIDE.toDouble() / max(w, h), sqrt(MAX_PIXELS.toDouble() / (w.toLong() * h)))
        var pw = (w * scale).roundToInt().coerceAtLeast(1)
        var ph = (h * scale).roundToInt().coerceAtLeast(1)
        while (pw.toLong() * ph > MAX_PIXELS || max(pw, ph) > MAX_SIDE) {
            if (pw >= ph) pw-- else ph--
        }
        return pw to ph
    }

    /** Nền chuyển màu dọc [pw]×[ph]: hàng đầu = top, hàng cuối = bottom. */
    fun gradient(bg: BuiltInBackground, pw: Int, ph: Int): IntArray {
        val out = IntArray(pw * ph)
        for (y in 0 until ph) {
            val t = if (ph == 1) 0f else y.toFloat() / (ph - 1)
            val row = lerp(bg.top, bg.bottom, t)
            java.util.Arrays.fill(out, y * pw, (y + 1) * pw, row)
        }
        return out
    }

    private fun lerp(a: Int, b: Int, t: Float): Int {
        var out = 0xFF shl 24
        for (shift in intArrayOf(16, 8, 0)) {
            val ca = (a ushr shift) and 255
            val cb = (b ushr shift) and 255
            out = out or ((ca + (cb - ca) * t).roundToInt().coerceIn(0, 255) shl shift)
        }
        return out
    }

    /** Phủ kín [pw]×[ph] bằng ảnh [src] (cắt giữa, không méo), lấy mẫu song tuyến. */
    fun coverFit(src: IntArray, sw: Int, sh: Int, pw: Int, ph: Int): IntArray {
        require(sw > 0 && sh > 0 && pw > 0 && ph > 0 && src.size >= sw * sh) { "bad size" }
        val scale = max(pw.toFloat() / sw, ph.toFloat() / sh)
        val cw = pw / scale // phần nguồn được dùng
        val chh = ph / scale
        val ox = (sw - cw) / 2f
        val oy = (sh - chh) / 2f
        val out = IntArray(pw * ph)
        for (y in 0 until ph) {
            val fy = (oy + (y + 0.5f) / scale - 0.5f).coerceIn(0f, (sh - 1).toFloat())
            val y0 = floor(fy).toInt()
            val y1 = min(y0 + 1, sh - 1)
            val ty = fy - y0
            for (x in 0 until pw) {
                val fx = (ox + (x + 0.5f) / scale - 0.5f).coerceIn(0f, (sw - 1).toFloat())
                val x0 = floor(fx).toInt()
                val x1 = min(x0 + 1, sw - 1)
                val tx = fx - x0
                var argb = 0
                for (shift in SHIFTS) {
                    val top = ((src[y0 * sw + x0] ushr shift) and 255) * (1 - tx) + ((src[y0 * sw + x1] ushr shift) and 255) * tx
                    val bot = ((src[y1 * sw + x0] ushr shift) and 255) * (1 - tx) + ((src[y1 * sw + x1] ushr shift) and 255) * tx
                    argb = argb or ((top + (bot - top) * ty).roundToInt().coerceIn(0, 255) shl shift)
                }
                out[y * pw + x] = argb
            }
        }
        return out
    }

    /**
     * Mảnh toàn khung: màu = [background], alpha = 1 − người (mặt nạ làm mềm hộp bán kính 2 ô lưới rồi lấy mẫu song
     * tuyến). Mặt nạ người rỗng (tổng < 0,5% diện tích) → null.
     */
    fun toPatch(background: IntArray, pw: Int, ph: Int, person: PersonMask): IntArray? {
        require(background.size >= pw * ph) { "bad background" }
        val mw = person.w
        val mh = person.h
        var sum = 0.0
        for (v in person.values) sum += (v.toInt() and 255) / 255.0
        if (sum < EMPTY_FRACTION * mw * mh) return null
        val grid = FloatArray(mw * mh) { (person.values[it].toInt() and 255) / 255f }
        boxBlur(grid, mw, mh, BLUR_RADIUS)
        val out = IntArray(pw * ph)
        for (y in 0 until ph) {
            val fy = ((y + 0.5f) * mh / ph - 0.5f).coerceIn(0f, (mh - 1).toFloat())
            val y0 = floor(fy).toInt()
            val y1 = min(y0 + 1, mh - 1)
            val ty = fy - y0
            for (x in 0 until pw) {
                val fx = ((x + 0.5f) * mw / pw - 0.5f).coerceIn(0f, (mw - 1).toFloat())
                val x0 = floor(fx).toInt()
                val x1 = min(x0 + 1, mw - 1)
                val tx = fx - x0
                val top = grid[y0 * mw + x0] * (1 - tx) + grid[y0 * mw + x1] * tx
                val bot = grid[y1 * mw + x0] * (1 - tx) + grid[y1 * mw + x1] * tx
                val p = (top + (bot - top) * ty).coerceIn(0f, 1f)
                val alpha = ((1f - p) * 255f).roundToInt()
                out[y * pw + x] = (alpha shl 24) or (background[y * pw + x] and 0xFFFFFF)
            }
        }
        return out
    }

    /** Làm mềm hộp (trung bình cửa sổ (2r+1)², biên kẹp), tách hai lượt. */
    private fun boxBlur(a: FloatArray, w: Int, h: Int, r: Int) {
        val tmp = FloatArray(a.size)
        val n = 2 * r + 1
        for (y in 0 until h) for (x in 0 until w) {
            var s = 0f
            for (k in -r..r) s += a[y * w + (x + k).coerceIn(0, w - 1)]
            tmp[y * w + x] = s / n
        }
        for (y in 0 until h) for (x in 0 until w) {
            var s = 0f
            for (k in -r..r) s += tmp[(y + k).coerceIn(0, h - 1) * w + x]
            a[y * w + x] = s / n
        }
    }
}
