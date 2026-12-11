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

    /** Uniform skin, face id from [faceFn] with full weight where it is set, whole image marked as person. */
    private fun masks(skin: Int, w: Int = 32, h: Int = 32, faceFn: ((Int, Int) -> Int)? = null): SkinMasks {
        val ids = ByteArray(w * h) { (faceFn?.invoke(it % w, it / w) ?: 0).toByte() }
        return SkinMasks(
            w, h, ByteArray(w * h) { skin.toByte() }, ids,
            ByteArray(w * h) { if (ids[it].toInt() != 0) 255.toByte() else 0 },
            ByteArray(w * h) { 255.toByte() },
        )
    }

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

    private val skinColor = rgb(200, 150, 120)

    /** Inside the synthetic face's oval (ellipse centre 0.5, radii 0.2 x 0.27), normalized coordinates. */
    private fun inFace(x: Float, y: Float): Boolean {
        val dx = (x - 0.5f) / 0.2f
        val dy = (y - 0.5f) / 0.27f
        return dx * dx + dy * dy <= 1f
    }

    /** n x n image: [inside] in the face oval, [outside] elsewhere; class mask 3 (face skin) in the oval, 0 elsewhere. */
    private fun faceScene(n: Int, outside: (Int, Int) -> Int): Pair<IntArray, CategoryMask> {
        val src = IntArray(n * n) { i ->
            val x = i % n
            val y = i / n
            if (inFace((x + 0.5f) / n, (y + 0.5f) / n)) skinColor else outside(x, y)
        }
        val cat = CategoryMask(n, n, ByteArray(n * n) { i -> if (inFace((i % n + 0.5f) / n, (i / n + 0.5f) / n)) 3 else 0 })
        return src to cat
    }

    private fun analysis(n: Int, vararg faces: FaceData) =
        PhotoAnalysis(imageW = n, imageH = n, faces = faces.toList(), maskW = n, maskH = n)

    @Test
    fun slimmedJawDoesNotWhitenTheBackgroundThatSlidesIn() {
        val n = 400
        val bg = rgb(30, 30, 30)
        val (src, cat) = faceScene(n) { _, _ -> bg }
        val a = analysis(n, SyntheticFace.frontal())
        val slim = BeautyMath.render(src, n, n, BeautyPlanner.plan(a, cat, EditParams(null, mapOf(Adjust.FACE_SLIM to 100f))))
        val whitenOnly = BeautyMath.render(src, n, n, BeautyPlanner.plan(a, cat, EditParams(null, mapOf(Adjust.SKIN_WHITEN to 100f))))
        val both = BeautyMath.render(
            src, n, n,
            BeautyPlanner.plan(a, cat, EditParams(null, mapOf(Adjust.FACE_SLIM to 100f, Adjust.SKIN_WHITEN to 100f))),
        )
        // The soft mask edge already tints the background next to the face a little; sliding background into the
        // old jaw strip must not tint it more than that.
        val edgeTint = src.indices.filter { src[it] == bg }.maxOf { ch(whitenOnly[it], 8) }
        var strip = 0
        var stripTint = 0
        for (i in src.indices) {
            if (slim[i] != bg) continue
            assertTrue(ch(both[i], 8) <= edgeTint + 1, "(${i % n},${i / n}) ${ch(both[i], 8)} > $edgeTint")
            if (src[i] != bg) {
                strip++ // vacated jaw strip: was face, now background
                stripTint += ch(both[i], 8) - 30
            }
        }
        assertTrue(strip > 200, "vacated strip $strip px")
        // Whitening as skin (mask 1) would add (255 - 30) * 0.18 = 40.5; the strip gets at most the soft-edge spill.
        val mean = stripTint.toFloat() / strip
        assertTrue(mean <= 0.35f * 40.5f, "mean tint in the vacated strip $mean")
    }

    @Test
    fun backgroundBesideTheJawIsNotBent() {
        val n = 500
        val face = SyntheticFace.frontal()
        val door = (0.3f * n - 0.1f * face.widthPx(n, n)).toInt() // a vertical edge 0.1 Wf left of the face
        val (src, cat) = faceScene(n) { x, _ -> if (x < door) rgb(40, 40, 40) else rgb(160, 160, 160) }
        val a = analysis(n, face)
        val p = EditParams(null, mapOf(Adjust.FACE_SLIM to 100f))

        /** Largest horizontal shift of the door edge (green crossing 100) over the jaw rows. */
        fun maxShift(out: IntArray): Float {
            var worst = 0f
            for (y in (0.35f * n).toInt()..(0.8f * n).toInt()) {
                var x = door - 15
                while (x < door + 15 && ch(out[y * n + x + 1], 8) < 100) x++
                val g0 = ch(out[y * n + x], 8)
                val g1 = ch(out[y * n + x + 1], 8)
                val at = x + (100f - g0) / (g1 - g0).coerceAtLeast(1)
                worst = maxOf(worst, abs(at - (door - 1 + 0.5f)))
            }
            return worst
        }
        val masked = maxShift(BeautyMath.render(src, n, n, BeautyPlanner.plan(a, cat, p)))
        assertTrue(masked <= 0.5f, "door edge moved $masked px with the person mask")
        // Without a class mask the person factor is 1 and the same warp bends it (the test can tell).
        val unmasked = maxShift(BeautyMath.render(src, n, n, BeautyPlanner.plan(a, null, p)))
        assertTrue(unmasked > 1f, "door edge moved $unmasked px without the person mask")
    }

    @Test
    fun perFaceWhitenFadesSmoothlyAndReachesTheNeck() {
        val n = 512
        val src = IntArray(n * n) { rgb(120, 100, 80) }
        val cat = CategoryMask(n, n, ByteArray(n * n) { 3 })
        val a = analysis(n, SyntheticFace.frontal())
        // "Tất cả" 0, "Mặt 1" 100.
        val p = EditParams(null, emptyMap(), mapOf(0 to mapOf(Adjust.SKIN_WHITEN to 100f)))
        val out = BeautyMath.render(src, n, n, BeautyPlanner.plan(a, cat, p))
        fun gain(x: Int, y: Int) = ch(out[y * n + x], 0) - 80 // blue gains the most
        val full = gain(n / 2, (0.55f * n).toInt())
        assertTrue(full > 30, "full whitening $full")
        var maxStep = 0
        for (y in (0.6f * n).toInt() until n) maxStep = maxOf(maxStep, abs(gain(n / 2, y) - gain(n / 2, y - 1)))
        for (x in 1 until n) {
            for (y in intArrayOf((0.7f * n).toInt(), (0.9f * n).toInt())) maxStep = maxOf(maxStep, abs(gain(x, y) - gain(x - 1, y)))
        }
        assertTrue(maxStep <= 0.3f * full, "step $maxStep of $full")
        assertTrue(gain(n / 2, (0.85f * n).toInt()) >= full / 2, "neck ${gain(n / 2, (0.85f * n).toInt())} of $full")
        assertEquals(0, gain(n / 10, (0.7f * n).toInt()))
    }

    @Test
    fun weightBlendsPerFaceAndAllValues() {
        val n = 16
        val src = IntArray(n * n) { rgb(120, 100, 80) }
        fun withWeight(wt: Int) = SkinMasks(
            4, 4, ByteArray(16) { 255.toByte() }, ByteArray(16) { 1 }, ByteArray(16) { wt.toByte() },
            ByteArray(16) { 255.toByte() },
        )
        fun gain(m: SkinMasks) = ch(BeautyMath.render(src, n, n, plan(m = m, wAll = 0f, wFace = floatArrayOf(100f)))[0], 0) - 80
        val half = gain(withWeight(128))
        assertEquals(0, gain(withWeight(0)))
        assertTrue(abs(half - gain(withWeight(255)) / 2) <= 1, "half weight $half vs ${gain(withWeight(255))}")
    }

    @Test
    fun marginCountsOnlyOverlappingOpsNotEveryFace() {
        val n = 1000
        val big = SyntheticFace.frontal(cx = 0.3f, scale = 0.5f)
        val small = SyntheticFace.frontal(cx = 0.8f, scale = 0.25f)
        val p = EditParams(
            null,
            mapOf(Adjust.EYE_ENLARGE to 100f, Adjust.FACE_SLIM to 100f, Adjust.CHIN_V to 100f, Adjust.NOSE_SLIM to 100f),
        )
        val one = BeautyPlanner.planWithMasks(analysis(n, big), null, p)
        val two = BeautyPlanner.planWithMasks(analysis(n, big, small), null, p)
        fun warpPart(b: BeautyPlan) = b.marginPx(n, n) - kotlin.math.ceil(b.radiusPx(n, n)).toInt() - 3
        assertEquals(warpPart(one), warpPart(two))
        assertTrue(warpPart(two) < kotlin.math.ceil(WarpField.bound(two.pixelOps(n, n))).toInt())
        assertTrue(warpPart(one) >= kotlin.math.ceil(WarpField.reach(one.pixelOps(n, n))).toInt())
    }

    @Test
    fun marginCoversBoundAndRho() {
        val op = WarpOp.Move(Vec2(0.5f, 0.5f), 0.2f, Vec2(0.01f, 0f))
        val p = plan(ops = listOf(op), rho = 0.01f)
        assertEquals(10 + 2 + 10 + 1, p.marginPx(1000, 500))
    }
}
