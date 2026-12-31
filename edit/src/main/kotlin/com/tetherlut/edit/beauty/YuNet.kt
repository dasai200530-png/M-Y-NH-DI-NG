package com.tetherlut.edit.beauty

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Khung khuôn mặt theo điểm ảnh. */
data class FaceBox(val x: Float, val y: Float, val w: Float, val h: Float, val score: Float = 1f) {
    val area: Float get() = w * h
    val size: Float get() = max(w, h)

    /** Phần của khung nhỏ hơn nằm trong khung kia, 0..1: 1 khi khung này bọc khung kia. */
    fun covers(o: FaceBox): Float {
        val iw = min(x + w, o.x + o.w) - max(x, o.x)
        val ih = min(y + h, o.y + o.h) - max(y, o.y)
        val small = min(area, o.area)
        return if (iw <= 0f || ih <= 0f || small <= 0f) 0f else iw * ih / small
    }
}

/**
 * Vào và ra của mô hình dò mặt YuNet (OpenCV Zoo, giấy phép MIT): ảnh vuông [SIDE] px, thứ tự màu BGR, 0..255. Tìm tốt mặt
 * từ khoảng 10 px trong khung đó, nhỏ hơn nhiều so với bộ dò đi kèm Face Landmarker. Chỗ chạy mạng nằm ở app.
 */
object YuNet {
    const val SIDE = 640
    val STRIDES = intArrayOf(8, 16, 32)
    const val MIN_SCORE = 0.6f

    /** Ảnh ARGB [w] × [h] thu vừa khung vuông, đặt ở góc trái trên, phần thừa để đen; trả mảng 3 × [SIDE] × [SIDE]. */
    fun input(argb: IntArray, w: Int, h: Int): FloatArray {
        require(argb.size.toLong() == w.toLong() * h) { "image size mismatch" }
        val (tw, th) = fitted(w, h)
        val out = FloatArray(3 * SIDE * SIDE)
        val plane = SIDE * SIDE
        for (y in 0 until th) {
            val y0 = (y.toLong() * h / th).toInt()
            val y1 = max(y0 + 1, ((y + 1L) * h / th).toInt())
            for (x in 0 until tw) {
                val x0 = (x.toLong() * w / tw).toInt()
                val x1 = max(x0 + 1, ((x + 1L) * w / tw).toInt())
                var r = 0
                var g = 0
                var b = 0
                for (yy in y0 until y1) for (xx in x0 until x1) {
                    val c = argb[yy * w + xx]
                    r += c shr 16 and 255
                    g += c shr 8 and 255
                    b += c and 255
                }
                val k = 1f / ((y1 - y0) * (x1 - x0))
                val o = y * SIDE + x
                out[o] = b * k
                out[plane + o] = g * k
                out[2 * plane + o] = r * k
            }
        }
        return out
    }

    /**
     * Đọc kết quả của mạng cho ảnh [w] × [h]. Mỗi mảng ứng với một bước lưới trong [STRIDES]: [cls] và [obj] mỗi ô một số,
     * [bbox] mỗi ô bốn số. Trả các khung đã bỏ trùng, theo điểm ảnh của ảnh đưa vào.
     */
    fun decode(cls: List<FloatArray>, obj: List<FloatArray>, bbox: List<FloatArray>, w: Int, h: Int): List<FaceBox> {
        val (tw, th) = fitted(w, h)
        val kx = w.toFloat() / tw
        val ky = h.toFloat() / th
        val found = ArrayList<FaceBox>()
        STRIDES.forEachIndexed { s, stride ->
            val n = SIDE / stride
            for (i in 0 until n * n) {
                val score = sqrt(cls[s][i].coerceIn(0f, 1f) * obj[s][i].coerceIn(0f, 1f))
                if (score < MIN_SCORE) continue
                val cx = (i % n + bbox[s][4 * i]) * stride
                val cy = (i / n + bbox[s][4 * i + 1]) * stride
                val bw = exp(bbox[s][4 * i + 2]) * stride
                val bh = exp(bbox[s][4 * i + 3]) * stride
                found += FaceBox((cx - bw / 2) * kx, (cy - bh / 2) * ky, bw * kx, bh * ky, score)
            }
        }
        return FarFaces.unique(found)
    }

    private fun fitted(w: Int, h: Int): Pair<Int, Int> {
        val s = SIDE.toFloat() / max(w, h)
        return (w * s).roundToInt().coerceIn(1, SIDE) to (h * s).roundToInt().coerceIn(1, SIDE)
    }
}
