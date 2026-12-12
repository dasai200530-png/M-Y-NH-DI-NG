package com.tetherlut.edit.quality

import com.tetherlut.edit.beauty.FaceData
import com.tetherlut.edit.beauty.FaceMesh
import com.tetherlut.edit.beauty.PhotoAnalysis
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Dựng mặt tổng hợp trong ảnh chuẩn hóa: mỗi mắt rộng [eyeW] (đơn vị pixel), cao = ratio * eyeW. */
internal fun syntheticFace(
    imageW: Int,
    imageH: Int,
    ratio: Float,
    faceWidthPx: Float = 400f,
    cx: Float = 0.5f,
    cy: Float = 0.5f,
    eyeW: Float = 60f,
): FaceData {
    val a = FloatArray(FaceMesh.COUNT * 2) { 0.5f }
    fun set(i: Int, xPx: Float, yPx: Float) {
        a[2 * i] = xPx / imageW
        a[2 * i + 1] = yPx / imageH
    }
    val mx = cx * imageW
    val my = cy * imageH
    set(FaceMesh.FACE_EDGE_R, mx - faceWidthPx / 2, my)
    set(FaceMesh.FACE_EDGE_L, mx + faceWidthPx / 2, my)
    fun eye(ex: Float, ey: Float, top: IntArray, bottom: IntArray, outer: Int, inner: Int) {
        set(outer, ex - eyeW / 2, ey)
        set(inner, ex + eyeW / 2, ey)
        val half = ratio * eyeW / 2
        for (k in 0..2) {
            set(top[k], ex, ey - half)
            set(bottom[k], ex, ey + half)
        }
    }
    eye(mx - 80f, my - 40f, intArrayOf(160, 159, 158), intArrayOf(144, 145, 153), 33, 133)
    eye(mx + 80f, my - 40f, intArrayOf(387, 386, 385), intArrayOf(373, 374, 380), 263, 362)
    return FaceData(a)
}

class EyeOpennessTest {
    @Test
    fun openEyes() {
        val f = syntheticFace(1000, 1000, 0.30f)
        assertEquals(0.30f, EyeOpenness.ratio(f, 1000, 1000), 0.01f)
        assertFalse(EyeOpenness.eyesClosed(f, 1000, 1000))
    }

    @Test
    fun closedEyes() {
        val f = syntheticFace(1000, 1000, 0.08f)
        assertTrue(EyeOpenness.eyesClosed(f, 1000, 1000))
    }

    @Test
    fun nonSquareImage() {
        assertFalse(EyeOpenness.eyesClosed(syntheticFace(2000, 500, 0.30f), 2000, 500))
        assertTrue(EyeOpenness.eyesClosed(syntheticFace(2000, 500, 0.08f), 2000, 500))
        assertEquals(0.30f, EyeOpenness.ratio(syntheticFace(500, 2000, 0.30f), 500, 2000), 0.01f)
    }

    private fun analysis(vararg faces: FaceData) =
        PhotoAnalysis(imageW = 1000, imageH = 1000, faces = faces.toList(), maskW = 1, maskH = 1)

    @Test
    fun anyClosedIgnoresSmallFaces() {
        val small = syntheticFace(1000, 1000, 0.05f, faceWidthPx = 30f)
        val big = syntheticFace(1000, 1000, 0.30f)
        assertFalse(EyeOpenness.anyClosed(analysis(small, big)))
        val bigClosed = syntheticFace(1000, 1000, 0.05f)
        assertTrue(EyeOpenness.anyClosed(analysis(big, bigClosed)))
        assertFalse(EyeOpenness.anyClosed(analysis()))
    }
}
