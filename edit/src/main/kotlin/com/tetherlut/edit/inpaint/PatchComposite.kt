package com.tetherlut.edit.inpaint

import com.tetherlut.edit.PatchRef
import kotlin.math.floor
import kotlin.math.roundToInt

object PatchComposite {
    /**
     * Co giãn song tuyến mảnh [patch] (pw×ph) vào khung [rect] (chuẩn hóa theo kích thước [dst])
     * rồi trộn theo alpha của mảnh. Alpha của [dst] giữ nguyên.
     */
    fun apply(dst: IntArray, w: Int, h: Int, patch: IntArray, pw: Int, ph: Int, rect: PatchRef) {
        if (pw <= 0 || ph <= 0 || w <= 0 || h <= 0) return
        val rx = rect.x * w
        val ry = rect.y * h
        val rw = rect.w * w
        val rh = rect.h * h
        if (rw <= 0f || rh <= 0f) return
        val x0 = floor(rx).toInt().coerceAtLeast(0)
        val y0 = floor(ry).toInt().coerceAtLeast(0)
        val x1 = kotlin.math.ceil(rx + rw).toInt().coerceAtMost(w)
        val y1 = kotlin.math.ceil(ry + rh).toInt().coerceAtMost(h)
        val ch = FloatArray(4)
        for (y in y0 until y1) {
            val v = (y + 0.5f - ry) / rh
            if (v < 0f || v > 1f) continue
            for (x in x0 until x1) {
                val u = (x + 0.5f - rx) / rw
                if (u < 0f || u > 1f) continue
                sample(patch, pw, ph, u * pw - 0.5f, v * ph - 0.5f, ch)
                val a = ch[0] / 255f
                if (a <= 0f) continue
                val d = dst[y * w + x]
                val r = blend(d shr 16 and 255, ch[1], a)
                val g = blend(d shr 8 and 255, ch[2], a)
                val b = blend(d and 255, ch[3], a)
                dst[y * w + x] = (d and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or b
            }
        }
    }

    private fun blend(d: Int, p: Float, a: Float) = (d + (p - d) * a).roundToInt().coerceIn(0, 255)

    private fun sample(p: IntArray, pw: Int, ph: Int, fx: Float, fy: Float, out: FloatArray) {
        val x0 = floor(fx).toInt()
        val y0 = floor(fy).toInt()
        val tx = fx - x0
        val ty = fy - y0
        out.fill(0f)
        for (j in 0..1) for (i in 0..1) {
            val wgt = (if (i == 0) 1f - tx else tx) * (if (j == 0) 1f - ty else ty)
            if (wgt == 0f) continue
            val px = p[(y0 + j).coerceIn(0, ph - 1) * pw + (x0 + i).coerceIn(0, pw - 1)]
            out[0] += wgt * (px ushr 24)
            out[1] += wgt * (px shr 16 and 255)
            out[2] += wgt * (px shr 8 and 255)
            out[3] += wgt * (px and 255)
        }
    }
}
