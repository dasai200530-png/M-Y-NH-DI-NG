package com.tetherlut.edit.beauty

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BeautyMathTest {
    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    private fun ch(c: Int, s: Int) = (c shr s) and 0xFF
    private fun luma(c: Int) = 0.299f * ch(c, 16) + 0.587f * ch(c, 8) + 0.114f * ch(c, 0)

    private fun masks(skin: Int, w: Int = 32, h: Int = 32, faceFn: ((Int, Int) -> Int)? = null) =
        SkinMasks(
            w, h, ByteArray(w * h) { skin.toByte() },
            ByteArray(w * h) { (faceFn?.invoke(it % w, it / w) ?: 0).toByte() },
        )

    private fun plan(
        ops: List<WarpOp> = emptyList(), m: SkinMasks? = null, sAll: Float = 0f, wAll: Float = 0f,
        sFace: FloatArray = FloatArray(0), wFace: FloatArray = FloatArray(0), rho: Float = 0.02f,
    ) = BeautyPlan(ops, m, sAll, wAll, sFace, wFace, rho)

    @Test
    fun identityPlanReturnsSameImage() {
        val src = IntArray(16 * 16) { rgb(it % 256, (it * 3) % 256, 7) }
        val p = BeautyPlanner.plan(null, null, EditParams.DEFAULT)
        assertTrue(p.isIdentity)
        assertContentEquals(src, BeautyMath.render(src, 16, 16, p))
        assertTrue(plan(m = masks(255)).isIdentity)
    }

    @Test
    fun planWithPrebuiltMasksMatchesPlanAndKeepsMasksInstance() {
        val a = PhotoAnalysis(imageW = 100, imageH = 50, faces = listOf(SyntheticFace.frontal()), maskW = 8, maskH = 8)
        val cat = CategoryMask(8, 8, ByteArray(64) { 3 })
        val p = EditParams(null, mapOf(Adjust.SKIN_SMOOTH to 40f, Adjust.FACE_SLIM to 30f), mapOf(0 to mapOf(Adjust.SKIN_WHITEN to 20f)))
        val built = SkinMask.build(cat, a.faces, a.imageW, a.imageH)
        val ref = BeautyPlanner.plan(a, cat, p)
        val got = BeautyPlanner.planWithMasks(a, built, p)
        assertTrue(got.masks === built)
        assertEquals(ref.ops, got.ops)
        assertEquals(ref.smoothAll, got.smoothAll)
        assertEquals(ref.whitenAll, got.whitenAll)
        assertContentEquals(ref.smoothFace, got.smoothFace)
        assertContentEquals(ref.whitenFace, got.whitenFace)
        assertEquals(ref.radiusNorm, got.radiusNorm)
        assertContentEquals(ref.masks!!.skin, got.masks!!.skin)
        assertContentEquals(ref.masks!!.faceId, got.masks!!.faceId)
        // Same masks instance across plans with different values.
        assertTrue(BeautyPlanner.planWithMasks(a, built, EditParams.DEFAULT).masks === built)
    }

    @Test
    fun plannerNormalizesAndIsIdentityWhenAllZero() {
        val a = PhotoAnalysis(imageW = 100, imageH = 50, faces = listOf(SyntheticFace.frontal()), maskW = 8, maskH = 8)
        assertTrue(BeautyPlanner.plan(a, null, EditParams.DEFAULT).isIdentity)
        val p = BeautyPlanner.plan(a, null, EditParams(null, mapOf(Adjust.EYE_ENLARGE to 50f), emptyMap()))
        assertTrue(!p.isIdentity)
        val op = p.ops[0] as WarpOp.Scale
        assertTrue(op.c.x in 0f..1f && op.c.y in 0f..1f && op.r < 1f)
        // face width 40 px, rho = 0.015 * 40 = 0.6 px, long edge 100
        assertEquals(0.006f, p.radiusNorm, 1e-6f)
    }

    @Test
    fun scaleEnlargesCircleAndLeavesOutsideAlone() {
        val n = 64
        val src = IntArray(n * n) { i ->
            val x = i % n - 31.5f
            val y = i / n - 31.5f
            if (sqrt(x * x + y * y) <= 6f) rgb(0, 0, 0) else rgb(255, 255, 255)
        }
        val op = WarpOp.Scale(Vec2(0.5f, 0.5f), 20f / n, 0.5f)
        val out = BeautyMath.render(src, n, n, plan(ops = listOf(op)))
        fun blacks(a: IntArray) = a.count { ch(it, 8) < 128 }
        assertTrue(blacks(out) > blacks(src) * 1.3, "${blacks(out)} vs ${blacks(src)}")
        for (i in src.indices) {
            val x = i % n - 31.5f
            val y = i / n - 31.5f
            if (sqrt(x * x + y * y) > 22f) assertEquals(src[i], out[i])
        }
    }

    private fun noisy(n: Int): IntArray {
        val rnd = Random(1)
        return IntArray(n * n) { val v = 128 + rnd.nextInt(-6, 7); rgb(v, v, v) }
    }

    private fun std(a: IntArray, lo: Int = 0, hi: Int = a.size): Double {
        val v = (lo until hi).map { ch(a[it], 8).toDouble() }
        val m = v.average()
        return sqrt(v.sumOf { (it - m) * (it - m) } / v.size)
    }

    @Test
    fun smoothReducesNoiseAndMaskZeroLeavesUnchanged() {
        val n = 64
        val src = noisy(n)
        val out = BeautyMath.render(src, n, n, plan(m = masks(255), sAll = 100f))
        assertTrue(std(out) <= 0.5 * std(src), "${std(out)} vs ${std(src)}")
        assertContentEquals(src, BeautyMath.render(src, n, n, plan(m = masks(0), sAll = 100f, wAll = 100f)))
    }

    @Test
    fun smoothKeepsBlackWhiteEdge() {
        val n = 64
        val src = IntArray(n * n) { if (it % n < n / 2) rgb(0, 0, 0) else rgb(255, 255, 255) }
        val out = BeautyMath.render(src, n, n, plan(m = masks(255), sAll = 100f))
        for (y in 0 until n) {
            for (x in 0 until n) {
                assertTrue(abs(ch(out[y * n + x], 8) - ch(src[y * n + x], 8)) <= 8, "x=$x y=$y")
            }
        }
    }

    @Test
    fun whitenBrightensMoreInBlue() {
        val n = 16
        val src = IntArray(n * n) { rgb(120, 100, 80) }
        val out = BeautyMath.render(src, n, n, plan(m = masks(255), wAll = 100f))
        assertTrue(luma(out[0]) > luma(src[0]) + 10)
        assertTrue(ch(out[0], 0) - 80 > ch(out[0], 16) - 120)
        assertContentEquals(src, BeautyMath.render(src, n, n, plan(m = masks(0), wAll = 100f)))
    }

    @Test
    fun faceIdSelectsPerFaceValue() {
        val n = 64
        val src = noisy(n)
        val m = masks(255, w = 64, h = 64, faceFn = { x, _ -> if (x < 32) 1 else 0 })
        val out = BeautyMath.render(src, n, n, plan(m = m, sAll = 100f, sFace = floatArrayOf(0f)))
        for (y in 0 until n) for (x in 0 until 32) assertEquals(src[y * n + x], out[y * n + x])
        var changed = 0
        for (y in 8 until 56) for (x in 36 until 60) if (out[y * n + x] != src[y * n + x]) changed++
        assertTrue(changed > 500)
        val out2 = BeautyMath.render(src, n, n, plan(m = m, sAll = 0f, sFace = floatArrayOf(100f)))
        for (y in 0 until n) for (x in 36 until n) assertEquals(src[y * n + x], out2[y * n + x])
        assertTrue(std(out2, 8 * n, 56 * n) < std(src, 8 * n, 56 * n))
    }

    private fun scene(n: Int): IntArray = IntArray(n * n) { i ->
        val x = (i % n + 0.5f) / n
        val y = (i / n + 0.5f) / n
        val d = sqrt((x - 0.5f) * (x - 0.5f) + (y - 0.5f) * (y - 0.5f))
        val g = (60 + 140 * x + 20 * y + (if (d < 0.12f) 40 else 0)).toInt().coerceIn(0, 255)
        rgb(g, (g * 0.85f).toInt(), (g * 0.7f).toInt())
    }

    private fun halve(a: IntArray, n: Int): IntArray {
        val h = n / 2
        return IntArray(h * h) { i ->
            val x = i % h
            val y = i / h
            var r = 0
            var g = 0
            var b = 0
            for (dy in 0..1) for (dx in 0..1) {
                val c = a[(2 * y + dy) * n + 2 * x + dx]
                r += ch(c, 16); g += ch(c, 8); b += ch(c, 0)
            }
            rgb((r + 2) / 4, (g + 2) / 4, (b + 2) / 4)
        }
    }

    @Test
    fun samePlanAtTwoResolutionsAgrees() {
        val ops = listOf(
            WarpOp.Scale(Vec2(0.5f, 0.5f), 0.3f, 0.25f),
            WarpOp.Move(Vec2(0.35f, 0.6f), 0.2f, Vec2(0.02f, 0f)),
        )
        val p = plan(ops = ops, m = masks(255, w = 64, h = 64), sAll = 100f, wAll = 60f, rho = 0.015f)
        val big = scene(256)
        val a = halve(BeautyMath.render(big, 256, 256, p), 256)
        val b = BeautyMath.render(halve(big, 256), 128, 128, p)
        var sum = 0.0
        for (i in a.indices) for (s in intArrayOf(0, 8, 16)) sum += abs(ch(a[i], s) - ch(b[i], s))
        val mean = sum / (a.size * 3)
        assertTrue(mean <= 3.0, "mean diff $mean")
    }

    @Test
    fun marginCoversBoundAndRho() {
        val op = WarpOp.Move(Vec2(0.5f, 0.5f), 0.2f, Vec2(0.01f, 0f))
        val p = plan(ops = listOf(op), rho = 0.01f)
        assertEquals(10 + 2 + 10 + 1, p.marginPx(1000, 500))
    }
}
