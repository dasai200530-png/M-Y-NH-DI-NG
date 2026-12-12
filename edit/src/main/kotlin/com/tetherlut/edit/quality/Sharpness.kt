package com.tetherlut.edit.quality

import com.tetherlut.edit.beauty.FaceMesh
import com.tetherlut.edit.beauty.PhotoAnalysis
import com.tetherlut.edit.inpaint.IntRect
import kotlin.math.floor
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

object Sharpness {
    const val FACE_MARGIN = 0.20f
    const val CENTER_FRACTION = 0.60f

    /** Phương sai Laplace 4 lân cận trong [region] (bỏ điểm chạm mép ảnh). */
    fun laplacianVariance(luma: ByteArray, w: Int, h: Int, region: IntRect): Float {
        val x0 = max(region.left, 1)
        val x1 = min(region.right, w - 1)
        val y0 = max(region.top, 1)
        val y1 = min(region.bottom, h - 1)
        if (x1 <= x0 || y1 <= y0) return 0f
        var sum = 0.0
        var sumSq = 0.0
        var n = 0L
        for (y in y0 until y1) {
            val row = y * w
            for (x in x0 until x1) {
                val c = luma[row + x].toInt() and 0xFF
                val l = luma[row + x - 1].toInt() and 0xFF
                val r = luma[row + x + 1].toInt() and 0xFF
                val u = luma[row - w + x].toInt() and 0xFF
                val d = luma[row + w + x].toInt() and 0xFF
                val v = (4 * c - l - r - u - d).toDouble()
                sum += v
                sumSq += v * v
                n++
            }
        }
        val mean = sum / n
        return max(0.0, sumSq / n - mean * mean).toFloat()
    }

    /** Khung đo độ nét trên lưới w x h: hợp các mặt nới 20%, không có mặt thì giữa 60% x 60%. */
    fun region(a: PhotoAnalysis?, w: Int, h: Int): IntRect {
        val faces = a?.faces.orEmpty()
        if (faces.isEmpty()) return centre(w, h)
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (f in faces) {
            for (i in 0 until FaceMesh.COUNT) {
                val x = f.landmarks[2 * i]
                val y = f.landmarks[2 * i + 1]
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
        }
        val padX = (maxX - minX) * FACE_MARGIN
        val padY = (maxY - minY) * FACE_MARGIN
        val left = floor((minX - padX) * w).toInt().coerceIn(0, w)
        val right = ceil((maxX + padX) * w).toInt().coerceIn(0, w)
        val top = floor((minY - padY) * h).toInt().coerceIn(0, h)
        val bottom = ceil((maxY + padY) * h).toInt().coerceIn(0, h)
        if (right <= left || bottom <= top) return centre(w, h)
        return IntRect(left, top, right, bottom)
    }

    private fun centre(w: Int, h: Int): IntRect {
        val m = (1f - CENTER_FRACTION) / 2f
        return IntRect(Math.round(w * m), Math.round(h * m), Math.round(w * (1f - m)), Math.round(h * (1f - m)))
    }
}
