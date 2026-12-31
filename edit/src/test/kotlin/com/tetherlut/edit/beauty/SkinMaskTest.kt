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
        assertEquals(1024, m.w)
        assertEquals(1024, m.h)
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
        assertEquals(0, m.idAt(0.9f, 0.9f))
        assertEquals(0, m.weightAt(0.9f, 0.9f))
        assertEquals(255, m.weightAt(0.5f, 0.5f))
    }

    private fun SkinMasks.weightAt(nx: Float, ny: Float) = faceWeight[(ny * h).toInt() * w + (nx * w).toInt()].toInt() and 0xFF
    private fun SkinMasks.personAt(nx: Float, ny: Float) = person[(ny * h).toInt() * w + (nx * w).toInt()].toInt() and 0xFF

    @Test
    fun faceWeightFallsOffSmoothlyAndCoversTheNeck() {
        val m = SkinMask.build(uniform(3), listOf(fullFace()), 1000, 1000)
        assertEquals(m.w * m.h, m.faceWeight.size)
        // Neck under the chin (chin at y 0.77): face 1 with a substantial weight.
        assertEquals(1, m.idAt(0.5f, 0.85f))
        assertTrue(m.weightAt(0.5f, 0.85f) >= 128, "neck weight ${m.weightAt(0.5f, 0.85f)}")
        // Per-face share = weight where id is face 1: no step over 30% between adjacent cells, across the jaw
        // (horizontal, y 0.7) and below the neck (vertical, x 0.5) and beside it (horizontal, y 0.9).
        fun share(x: Int, y: Int): Int {
            val i = y * m.w + x
            return if (m.faceId[i].toInt() == 1) m.faceWeight[i].toInt() and 0xFF else 0
        }
        var maxStep = 0
        for (x in 1 until m.w) {
            for (y in intArrayOf((0.7f * m.h).toInt(), (0.9f * m.h).toInt())) {
                maxStep = maxOf(maxStep, kotlin.math.abs(share(x, y) - share(x - 1, y)))
            }
        }
        for (y in 1 until m.h) maxStep = maxOf(maxStep, kotlin.math.abs(share(m.w / 2, y) - share(m.w / 2, y - 1)))
        assertTrue(maxStep <= (0.3f * 255).toInt(), "max step $maxStep")
        // It does fall off: zero well away from the face.
        assertEquals(0, share((0.1f * m.w).toInt(), (0.7f * m.h).toInt()))
    }

    @Test
    fun personMaskIsEveryNonBackgroundClassSoftlyFeathered() {
        val w = 64
        // Left half background, right half clothes; a hair block at the top left.
        val data = ByteArray(w * w) { i -> if (i % w >= w / 2) 4 else if (i / w < 8 && i % w < 8) 1 else 0 }
        val m = SkinMask.build(CategoryMask(w, w, data), emptyList(), 1000, 1000)
        assertEquals(m.w * m.h, m.person.size)
        assertEquals(0, m.personAt(0.25f, 0.5f))
        assertEquals(255, m.personAt(0.75f, 0.5f))
        assertEquals(255, m.personAt(0.02f, 0.02f))
        val edge = m.personAt(0.5f, 0.5f)
        assertTrue(edge in 1..254, "feathered edge, was $edge")
        for (cls in intArrayOf(1, 2, 3, 4, 5)) assertTrue(SkinMask.build(uniform(cls), emptyList(), 800, 600).person.all { it.toInt() == -1 })
        assertTrue(SkinMask.build(uniform(0), emptyList(), 800, 600).person.all { it.toInt() == 0 })
    }

    /** Da giáp nền: mặt nạ da không loang ra nền xa hơn mặt nạ người. */
    @Test
    fun skinNeverReachesPastThePersonMask() {
        val n = 256
        val m = SkinMask.build(CategoryMask(n, n, ByteArray(n * n) { if (it % n < n / 2) 3 else 0 }), emptyList(), 1000, 1000)
        for (i in m.skin.indices) assertTrue((m.skin[i].toInt() and 0xFF) <= (m.person[i].toInt() and 0xFF))
    }

    @Test
    fun warpPlaneIsFullOnThePersonAndFallsOffOverThreePercent() {
        val n = 256
        val m = SkinMask.build(CategoryMask(n, n, ByteArray(n * n) { if (it % n < n / 2) 4 else 0 }), emptyList(), 1000, 1000)
        fun at(x: Int) = m.warp[512 * m.w + x].toInt() and 0xFF
        for (x in 0..511) assertEquals(255, at(x))
        assertEquals(128, at(511 + 15), 6)
        assertEquals(0, at(511 + 31))
        for (x in 1 until m.w) assertTrue(at(x - 1) - at(x) in 0..10, "bậc ở $x: ${at(x - 1)} -> ${at(x)}")
        assertTrue(SkinMask.build(uniform(0), emptyList(), 800, 600).warp.all { it.toInt() == 0 })
    }

    private fun assertEquals(expected: Int, actual: Int, within: Int) =
        assertTrue(kotlin.math.abs(expected - actual) <= within, "$actual, mong $expected ± $within")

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
    fun sizeHasLongEdge1024AndKeepsAspect() {
        val land = SkinMask.build(uniform(3, 100, 75), emptyList(), 4000, 3000)
        assertEquals(1024, land.w)
        assertEquals(768, land.h)
        val port = SkinMask.build(uniform(3, 75, 100), emptyList(), 3000, 4000)
        assertEquals(768, port.w)
        assertEquals(1024, port.h)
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

    @Test
    fun clothesMaskIsClass4WithOneRadius4BoxPass() {
        val n = 256
        val cat = CategoryMask(n, n, ByteArray(n * n) { if (it % n < n / 2) 4 else 3 })
        val m = SkinMask.build(cat, emptyList(), 1000, 1000)
        assertEquals(1024 * 1024, m.clothes.size)
        fun at(x: Int, y: Int = 512) = m.clothes[y * m.w + x].toInt() and 0xFF
        assertEquals(255, at(200))
        assertEquals(0, at(800))
        // Boundary between cells 511 and 512: a window of 9 cells with 5 (cell 511) or 4 (cell 512) of them inside.
        assertEquals(142, at(511))
        assertEquals(113, at(512))
        assertEquals(0, at(517))
        // Class 4 is never skin; class 3 is skin, never clothes.
        assertEquals(0, m.skin[512 * m.w + 200].toInt() and 0xFF)
        assertEquals(0, SkinMask.build(uniform(3), emptyList(), 1000, 1000).clothes.max().toInt())
    }
}
