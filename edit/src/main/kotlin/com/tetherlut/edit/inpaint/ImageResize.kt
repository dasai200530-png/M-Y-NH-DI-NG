package com.tetherlut.edit.inpaint

import kotlin.math.floor
import kotlin.math.roundToInt

object ImageResize {
    /** Co giãn song tuyến ảnh ARGB [src] (sw×sh) về dw×dh (tâm điểm ảnh trùng tâm). */
    fun bilinear(src: IntArray, sw: Int, sh: Int, dw: Int, dh: Int): IntArray {
        require(sw > 0 && sh > 0 && dw > 0 && dh > 0 && src.size >= sw * sh) { "bad size" }
        if (sw == dw && sh == dh) return src.copyOf(dw * dh)
        val out = IntArray(dw * dh)
        val xs = sw.toFloat() / dw
        val ys = sh.toFloat() / dh
        for (y in 0 until dh) {
            val fy = ((y + 0.5f) * ys - 0.5f).coerceIn(0f, (sh - 1).toFloat())
            val y0 = floor(fy).toInt()
            val y1 = minOf(y0 + 1, sh - 1)
            val ty = fy - y0
            for (x in 0 until dw) {
                val fx = ((x + 0.5f) * xs - 0.5f).coerceIn(0f, (sw - 1).toFloat())
                val x0 = floor(fx).toInt()
                val x1 = minOf(x0 + 1, sw - 1)
                val tx = fx - x0
                val p00 = src[y0 * sw + x0]
                val p10 = src[y0 * sw + x1]
                val p01 = src[y1 * sw + x0]
                val p11 = src[y1 * sw + x1]
                var argb = 0
                for (shift in intArrayOf(24, 16, 8, 0)) {
                    val a = ((p00 ushr shift) and 255) * (1 - tx) + ((p10 ushr shift) and 255) * tx
                    val b = ((p01 ushr shift) and 255) * (1 - tx) + ((p11 ushr shift) and 255) * tx
                    val v = (a * (1 - ty) + b * ty).roundToInt().coerceIn(0, 255)
                    argb = argb or (v shl shift)
                }
                out[y * dw + x] = argb
            }
        }
        return out
    }
}
