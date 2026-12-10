package com.tetherlut.edit.beauty

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SkinMaskTest {
    private fun uniform(cls: Int, w: Int = 256, h: Int = 256) =
        CategoryMask(w, h, ByteArray(w * h) { cls.toByte() })

    /** Synthetic face with eyes, brows and lips filled in around the known anchor points. */
    private fun fullFace(cx: Float = 0.5f, cy: Float = 0.5f, scale: Float = 1f, browRy: Float = 0.02f): FaceData {
        val base = SyntheticFace.frontal(cx, cy, scale)
        val a = base.landmarks.copyOf()
        fun set(i: Int, x: Float, y: Float) {
            a[2 * i] = cx + (x - 0.5f) * scale
            a[2 * i + 1] = cy + (y - 0.5f) * scale
        }
        fun ring(ids: IntArray, mx: Float, my: Float, rx: Float, ry: Float) {
            ids.forEachIndexed { n, i ->
                val t = 2.0 * Math.PI * n / ids.size
                set(i, mx + rx * Math.cos(t).toFloat(), my + ry * Math.sin(t).toFloat())
            }
        }
        ring(FaceMesh.RIGHT_EYE, 0.405f, 0.42f, 0.045f, 0.02f)
        ring(FaceMesh.LEFT_EYE, 0.595f, 0.42f, 0.045f, 0.02f)
        ring(FaceMesh.RIGHT_BROW, 0.405f, 0.35f, 0.05f, browRy)
        ring(FaceMesh.LEFT_BROW, 0.595f, 0.35f, 0.05f, browRy)
        ring(FaceMesh.LIPS_OUTER, 0.5f, 0.66f, 0.07f, 0.03f)
        return FaceData(a)
    }

    private fun SkinMasks.skinAt(nx: Float, ny: Float) = skin[(ny * h).toInt() * w + (nx * w).toInt()].toInt() and 0xFF
    private fun SkinMasks.idAt(nx: Float, ny: Float) = faceId[(ny * h).toInt() * w + (nx * w).toInt()].toInt()

    @Test
    fun faceSkinIsOnAtCheeksAndOffAtEyesLipsBrows() {
        val m = SkinMask.build(uniform(3), listOf(fullFace()), 1000, 1000)
        assertEquals(512, m.w)
        assertEquals(512, m.h)
        assertEquals(255, m.skinAt(0.38f, 0.56f))
        assertEquals(255, m.skinAt(0.62f, 0.56f))
        assertEquals(0, m.skinAt(0.405f, 0.42f))
        assertEquals(0, m.skinAt(0.595f, 0.42f))
        assertEquals(0, m.skinAt(0.5f, 0.66f))
        assertEquals(0, m.skinAt(0.405f, 0.35f))
        assertEquals(0, m.skinAt(0.595f, 0.35f))
    }

    @Test
    fun thinBrowAndSmallFaceStayFullyProtected() {
        val thin = SkinMask.build(uniform(3), listOf(fullFace(browRy = 0.008f)), 1000, 1000)
        assertEquals(255, thin.skinAt(0.38f, 0.56f))
        assertEquals(0, thin.skinAt(0.405f, 0.35f))
        assertEquals(0, thin.skinAt(0.595f, 0.35f))
        val small = SkinMask.build(uniform(3), listOf(fullFace(scale = 0.25f)), 1000, 1000)
        fun at(x: Float, y: Float) = small.skinAt(0.5f + (x - 0.5f) * 0.25f, 0.5f + (y - 0.5f) * 0.25f)
        assertEquals(0, at(0.405f, 0.42f))
        assertEquals(0, at(0.595f, 0.42f))
        assertEquals(0, at(0.5f, 0.66f))
        assertEquals(0, at(0.405f, 0.35f))
    }

    @Test
    fun faceIdIsOneInsideOvalAndZeroOutside() {
        val m = SkinMask.build(uniform(3), listOf(fullFace()), 1000, 1000)
        assertEquals(1, m.idAt(0.5f, 0.5f))
        assertEquals(1, m.idAt(0.38f, 0.56f))
        assertEquals(0, m.idAt(0.05f, 0.05f))
        assertEquals(0, m.idAt(0.5f, 0.9f))
    }

    @Test
    fun nonSkinClassesGiveZeroAndBodySkinGives255() {
        for (cls in intArrayOf(0, 1, 4, 5)) {
            val m = SkinMask.build(uniform(cls), emptyList(), 800, 600)
            assertTrue(m.skin.all { it.toInt() == 0 }, "class $cls")
        }
        val body = SkinMask.build(uniform(2), emptyList(), 800, 600)
        assertEquals(255, body.skinAt(0.5f, 0.5f))
        assertEquals(255, body.skinAt(0.1f, 0.1f))
    }

    @Test
    fun noFacesGivesEmptyFaceIdAndClassDrivenSkin() {
        val w = 64
        val h = 64
        val data = ByteArray(w * h) { i -> if (i % w < w / 2) 2 else 0 }
        val m = SkinMask.build(CategoryMask(w, h, data), emptyList(), 1000, 1000)
        assertTrue(m.faceId.all { it.toInt() == 0 })
        assertEquals(255, m.skinAt(0.1f, 0.5f))
        assertEquals(0, m.skinAt(0.9f, 0.5f))
        val edge = m.skinAt(0.5f, 0.5f)
        assertTrue(edge in 1..254, "softened edge, was $edge")
    }

    @Test
    fun sizeHasLongEdge512AndKeepsAspect() {
        val land = SkinMask.build(uniform(3, 100, 75), emptyList(), 4000, 3000)
        assertEquals(512, land.w)
        assertEquals(384, land.h)
        val port = SkinMask.build(uniform(3, 75, 100), emptyList(), 3000, 4000)
        assertEquals(384, port.w)
        assertEquals(512, port.h)
        assertEquals(land.w * land.h, land.skin.size)
        assertEquals(port.w * port.h, port.faceId.size)
    }

    @Test
    fun twoFacesGetCodesInLeftToRightOrder() {
        val left = fullFace(0.25f, 0.5f, 0.4f)
        val right = fullFace(0.75f, 0.5f, 0.4f)
        val m = SkinMask.build(uniform(3), listOf(left, right), 1000, 1000)
        assertEquals(1, m.idAt(0.25f, 0.5f))
        assertEquals(2, m.idAt(0.75f, 0.5f))
        assertEquals(0, m.idAt(0.5f, 0.5f))
    }

    @Test
    fun laterFaceWinsWhereFacesOverlap() {
        val a = fullFace(0.45f, 0.5f, 0.6f)
        val b = fullFace(0.55f, 0.5f, 0.6f)
        val m = SkinMask.build(uniform(3), listOf(a, b), 1000, 1000)
        assertEquals(2, m.idAt(0.5f, 0.5f))
        assertEquals(1, m.idAt(0.4f, 0.5f))
    }
}
