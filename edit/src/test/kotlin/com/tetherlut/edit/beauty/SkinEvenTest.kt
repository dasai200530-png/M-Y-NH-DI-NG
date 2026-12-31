package com.tetherlut.edit.beauty

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** "Đều màu": sắc da loang được kéo về màu da xung quanh; kênh đỏ (vân da, khối mặt) và mọi thứ ngoài da giữ nguyên. */
class SkinEvenTest {
    private val n = 200

    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    private fun ch(c: Int, s: Int) = (c shr s) and 0xFF
    private fun redness(c: Int) = ch(c, 16) - (ch(c, 8) + ch(c, 0)) / 2f

    private val skin = rgb(205, 165, 140)

    /** Da đều, một đốm đỏ bán kính 8 ở giữa, cột bên phải (x >= 150) là "áo" xanh ngoài mặt nạ da. */
    private val blotchy = IntArray(n * n) {
        val x = it % n
        val y = it / n
        when {
            x >= 150 -> rgb(40, 60, 200)
            hypot(x - 80f, y - 100f) <= 8f -> rgb(215, 140, 125)
            else -> skin
        }
    }

    private fun masks(skinAt: (Int, Int) -> Int, face: (Int, Int) -> Int = { _, _ -> 0 }): SkinMasks {
        val ids = ByteArray(n * n) { face(it % n, it / n).toByte() }
        return SkinMasks(
            n, n, ByteArray(n * n) { skinAt(it % n, it / n).toByte() }, ids,
            ByteArray(n * n) { if (ids[it].toInt() != 0) 255.toByte() else 0 }, ByteArray(n * n) { 255.toByte() },
        )
    }

    private val leftOnly = masks({ x, _ -> if (x < 150) 255 else 0 })

    private fun plan(
        m: SkinMasks? = leftOnly, all: Float = 100f, face: FloatArray = FloatArray(0), smooth: Float = 0f, rho: Float = 0.02f / 4,
    ) = BeautyPlan(emptyList(), m, smooth, 0f, FloatArray(0), FloatArray(0), rho, evenAll = all, evenFace = face)

    @Test
    fun redBlotchTakesTheColourOfTheSkinAroundIt() {
        // Vòng lấy màu 10 và 20 điểm ảnh: ra ngoài đốm bán kính 8.
        val out = BeautyMath.render(blotchy, n, n, plan(rho = 0.1f / BeautyMath.EVEN_RADIUS))
        val i = 100 * n + 80
        assertTrue(ch(out[i], 8) > ch(blotchy[i], 8), "vết đỏ phải sáng lên như da, không thành chấm xám")
        val excess = redness(blotchy[i]) - redness(skin)
        val left = redness(out[i]) - redness(skin)
        assertTrue(left < 0.4f * excess, "đỏ dư $excess còn $left")
    }

    @Test
    fun redChannelIsKeptEverywhereSoTextureStays() {
        val rnd = java.util.Random(4)
        val src = IntArray(n * n) {
            val k = rnd.nextInt(25) - 12
            val c = blotchy[it]
            rgb((ch(c, 16) + k).coerceIn(0, 255), (ch(c, 8) + k).coerceIn(0, 255), (ch(c, 0) + k).coerceIn(0, 255))
        }
        val out = BeautyMath.render(src, n, n, plan(rho = 0.1f / BeautyMath.EVEN_RADIUS))
        assertTrue(src.indices.all { ch(src[it], 16) == ch(out[it], 16) })
        // Vân ở kênh lục trên vùng da đều cũng còn nguyên cỡ.
        fun spread(px: IntArray): Double {
            val v = (20 until 60).flatMap { y -> (20 until 60).map { x -> ch(px[y * n + x], 8).toDouble() } }
            return kotlin.math.sqrt(v.map { (it - v.average()) * (it - v.average()) }.average())
        }
        assertTrue(spread(out) > 0.75 * spread(src), "vân ${spread(src)} còn ${spread(out)}")
        assertTrue(src.indices.count { src[it] != out[it] } > n * n / 2)
    }

    @Test
    fun uniformSkinAndEverythingOutsideTheMaskStay() {
        val out = BeautyMath.render(blotchy, n, n, plan(rho = 0.1f / BeautyMath.EVEN_RADIUS))
        for (y in 0 until n) {
            for (x in 150 until n) assertEquals(blotchy[y * n + x], out[y * n + x])
            // Da sát áo xanh: áo không phải da nên không nhuộm màu sang.
            for (x in 120 until 149) {
                for (s in intArrayOf(16, 8, 0)) {
                    val d = abs(ch(out[y * n + x], s) - ch(skin, s))
                    assertTrue(d <= 2, "($x,$y) lệch $d")
                }
            }
        }
    }

    @Test
    fun zeroIsBitIdenticalToAPlanWithoutIt() {
        val p = plan(all = 0f, face = floatArrayOf(0f), smooth = 60f)
        val old = BeautyPlan(emptyList(), leftOnly, 60f, 0f, FloatArray(0), FloatArray(0), 0.005f)
        assertFalse(p.hasEven)
        assertEquals(old.marginPx(n, n), p.marginPx(n, n))
        assertContentEquals(BeautyMath.render(blotchy, n, n, old), BeautyMath.render(blotchy, n, n, p))
        assertTrue(plan(all = 0f).isIdentity)
        assertTrue(plan(m = null).isIdentity)
    }

    @Test
    fun perFaceValueOnlyTouchesThatFace() {
        val m = masks({ _, _ -> 255 }) { x, _ -> if (x < 100) 1 else 2 }
        val src = IntArray(n * n) {
            val x = it % n
            val y = it / n
            if (hypot(x - 50f, y - 100f) <= 8f || hypot(x - 150f, y - 100f) <= 8f) rgb(215, 140, 125) else skin
        }
        val p = plan(m, all = 0f, face = floatArrayOf(0f, 100f), rho = 0.1f / BeautyMath.EVEN_RADIUS)
        assertTrue(p.hasEven && !p.isIdentity)
        val out = BeautyMath.render(src, n, n, p)
        assertEquals(src[100 * n + 50], out[100 * n + 50])
        assertTrue(redness(out[100 * n + 150]) < redness(src[100 * n + 150]) - 10)
    }

    @Test
    fun marginCoversTheWiderRadius() {
        val p = plan(rho = 0.005f)
        assertEquals(0.005f * 1000 * BeautyMath.EVEN_RADIUS, p.evenRadiusPx(1000, 500))
        assertEquals(2 + ceil(p.evenRadiusPx(1000, 500)).toInt() + 1, p.marginPx(1000, 500))
    }

    @Test
    fun plannerReadsSceneAndFaceValues() {
        val face = SyntheticFace.frontal()
        val a = PhotoAnalysis(imageW = n, imageH = n, faces = listOf(face), maskW = n, maskH = n)
        val cat = CategoryMask(n, n, ByteArray(n * n) { 3 })
        val p = EditParams(null, mapOf(Adjust.SKIN_EVEN to 30f), mapOf(0 to mapOf(Adjust.SKIN_EVEN to 80f)))
        val b = BeautyPlanner.plan(a, cat, p)
        assertEquals(30f, b.evenAll)
        assertContentEquals(floatArrayOf(80f), b.evenFace)
        assertTrue(b.hasEven)
    }
}
