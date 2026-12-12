package com.tetherlut.edit.quality

import com.tetherlut.edit.beauty.FaceData
import com.tetherlut.edit.beauty.PhotoAnalysis
import kotlin.math.max

/** Độ mở mắt từ 478 điểm FaceMesh: trung bình 3 khoảng dọc / khoảng ngang của mỗi mắt. */
object EyeOpenness {
    const val CLOSED_RATIO = 0.17f
    const val MIN_FACE_FRACTION = 0.04f

    private val RIGHT_TOP = intArrayOf(160, 159, 158)
    private val RIGHT_BOTTOM = intArrayOf(144, 145, 153)
    private val LEFT_TOP = intArrayOf(387, 386, 385)
    private val LEFT_BOTTOM = intArrayOf(373, 374, 380)

    private fun eye(f: FaceData, w: Int, h: Int, top: IntArray, bottom: IntArray, outer: Int, inner: Int): Float {
        val horiz = (f.point(outer, w, h) - f.point(inner, w, h)).length()
        if (horiz <= 0f) return 0f
        var sum = 0f
        for (k in top.indices) sum += (f.point(top[k], w, h) - f.point(bottom[k], w, h)).length()
        return sum / top.size / horiz
    }

    fun ratio(face: FaceData, imageW: Int, imageH: Int): Float {
        val r = eye(face, imageW, imageH, RIGHT_TOP, RIGHT_BOTTOM, 33, 133)
        val l = eye(face, imageW, imageH, LEFT_TOP, LEFT_BOTTOM, 263, 362)
        return (r + l) / 2f
    }

    fun eyesClosed(face: FaceData, imageW: Int, imageH: Int): Boolean =
        ratio(face, imageW, imageH) < CLOSED_RATIO

    /** Có mặt đủ lớn nào nhắm mắt; mặt nhỏ hơn [MIN_FACE_FRACTION] cạnh dài bị bỏ qua. */
    fun anyClosed(a: PhotoAnalysis): Boolean {
        val minW = MIN_FACE_FRACTION * max(a.imageW, a.imageH)
        return a.faces.any { it.widthPx(a.imageW, a.imageH) >= minW && eyesClosed(it, a.imageW, a.imageH) }
    }
}
