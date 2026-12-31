package com.tetherlut.edit.beauty

import kotlin.math.roundToInt
import kotlin.math.PI
import kotlin.math.sin
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.PushStroke
import com.tetherlut.edit.RestoreDot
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
        val got = BeautyPlanner.planWithMasks(a, built, cat, p)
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
        assertTrue(BeautyPlanner.planWithMasks(a, built, cat, EditParams.DEFAULT).masks === built)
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
    fun smoothEvensColourPatchesAndMaskZeroLeavesUnchanged() {
        val n = 64
        // Đốm màu 4 px trên vòng làm mịn 6,4 px. (Nhiễu từng điểm ảnh là vân da, cố ý giữ lại.)
        val src = IntArray(n * n) { val v = 128 + if ((it % n / 4 + it / n / 4) % 2 == 0) 5 else -5; rgb(v, v, v) }
        val out = BeautyMath.render(src, n, n, plan(m = masks(255), sAll = 100f, rho = 0.1f))
        assertTrue(std(out) <= 0.75 * std(src), "${std(out)} vs ${std(src)}")
        assertContentEquals(src, BeautyMath.render(src, n, n, plan(m = masks(0), sAll = 100f, wAll = 100f)))
    }

    @Test
    fun smoothEvensBlotchesButKeepsFineSkinTexture() {
        val n = 128
        // Một lỗ chân lông (1 px, +20) trên nền da phẳng: phần lớn phải còn (bản đầu chỉ còn khoảng 20 %).
        val flat = IntArray(n * n) { rgb(128, 128, 128) }
        flat[64 * n + 64] = rgb(148, 148, 148)
        val p = plan(m = masks(255), sAll = 100f, rho = 0.25f)
        val pore = ch(BeautyMath.render(flat, n, n, p)[64 * n + 64], 8) - 128
        assertTrue(pore in 15..21, "lỗ chân lông còn $pore / 20")
        // Vết loang lớn (chu kỳ 64 px, biên độ 12): phải được làm đều đi.
        val blotchy = IntArray(n * n) { val v = (128 + 12.0 * sin(2 * PI * (it % n) / 64.0)).roundToInt(); rgb(v, v, v) }
        val out = BeautyMath.render(blotchy, n, n, p)
        fun amp(a: IntArray): Int {
            val row = (0 until n).map { ch(a[64 * n + it], 8) }
            return row.max() - row.min()
        }
        assertTrue(amp(out) <= 0.8 * amp(blotchy), "vết loang ${amp(out)} vs ${amp(blotchy)}")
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
    fun pushStrokeCarriesThePersonIntoTheBackground() {
        // Người tối ở nửa trái (mặt nạ người = 255), nền sáng ở nửa phải (0). Đẩy mép người sang phải 10 px.
        val n = 64
        val src = IntArray(n * n) { if (it % n < n / 2) rgb(40, 40, 40) else rgb(200, 200, 200) }
        val person = ByteArray(n * n) { if (it % n < n / 2) 255.toByte() else 0 }
        val m = SkinMasks(n, n, ByteArray(n * n), ByteArray(n * n), ByteArray(n * n), person)
        val push = WarpOp.Move(Vec2(34f / n, 0.5f), 20f / n, Vec2(10f / n, 0f))
        val out = BeautyMath.render(src, n, n, plan(ops = listOf(push), m = m))
        // Cọ đẩy không bị chặn theo mặt nạ: phần người đi theo ngón tay ra phía nền, không bị nền đè mất.
        assertTrue(ch(out[(n / 2) * n + 38], 8) < 120, "mép người không theo nét đẩy: ${ch(out[(n / 2) * n + 38], 8)}")
        assertTrue(ch(out[(n / 2) * n + 20], 8) < 60, "phần trong người bị nền đè: ${ch(out[(n / 2) * n + 20], 8)}")
        // Cùng op nhưng chặn theo người (mặt, thân): nền không đổi.
        val gated = BeautyMath.render(src, n, n, plan(ops = listOf(push.gate()), m = m))
        assertEquals(200, ch(gated[(n / 2) * n + 38], 8))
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
        val one = BeautyPlanner.planWithMasks(analysis(n, big), null, null, p)
        val two = BeautyPlanner.planWithMasks(analysis(n, big, small), null, null, p)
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

    // ---- Plan 4 task 4 ----

    @Test
    fun plan3FaceSkinOutputIsBitIdenticalWhenNewValuesAreZero() {
        val n = 160
        val (src, cat) = faceScene(n) { x, y -> rgb(20 + x % 90, 40 + y % 70, 60 + (x * y) % 50) }
        val a = analysis(n, SyntheticFace.frontal())
        val p = EditParams(
            null,
            mapOf(
                Adjust.FACE_SLIM to 80f, Adjust.EYE_ENLARGE to 60f, Adjust.CHIN_V to 40f, Adjust.NOSE_SLIM to 50f,
                Adjust.SKIN_SMOOTH to 70f, Adjust.SKIN_WHITEN to 50f,
            ),
        )
        val out = BeautyMath.render(src, n, n, BeautyPlanner.plan(a, cat, p))
        // Captured on the plan-3 code (commit 730fc59) before the plan-4 edits; re-captured when skin smoothing
        // started keeping fine skin texture (TEXTURE_KEEP) and the face warps got lighter (WarpPlanner.EYE_A ...), and
        // when the warp moved to Catmull-Rom sampling with its own mask plane (RenderKey.BEAUTY_ALGORITHM 2).
        assertEquals(PLAN3_CHECKSUM, out.contentHashCode())
    }

    /** Body with visible hips (23/24 at [hipY]) and ankles (27/28 at [ankleY]); everything else invisible. */
    private fun legBody(hipY: Float, ankleY: Float?): BodyData {
        val lm = FloatArray(PoseMesh.COUNT * 3)
        fun set(i: Int, x: Float, y: Float) {
            lm[3 * i] = x; lm[3 * i + 1] = y; lm[3 * i + 2] = 1f
        }
        set(PoseMesh.L_HIP, 0.45f, hipY); set(PoseMesh.R_HIP, 0.55f, hipY)
        if (ankleY != null) {
            set(PoseMesh.L_ANKLE, 0.45f, ankleY); set(PoseMesh.R_ANKLE, 0.55f, ankleY)
        }
        return BodyData(lm)
    }

    private fun legAnalysis(n: Int, hipY: Float, ankleY: Float?) =
        PhotoAnalysis(imageW = n, imageH = n, faces = emptyList(), maskW = n, maskH = n, bodies = listOf(legBody(hipY, ankleY)))

    private fun red(c: Int) = ch(c, 16)

    @Test
    fun autoLegStartIsTheLowestHipOrDefault() {
        assertEquals(0.55f, BeautyPlanner.autoLegStart(emptyList()), 1e-6f)
        assertEquals(0.6f, BeautyPlanner.autoLegStart(listOf(legBody(0.5f, 0.9f), legBody(0.6f, 0.95f))), 1e-6f)
        // Hông không thấy → bỏ qua người đó.
        val hidden = legBody(0.7f, 0.9f).landmarks.copyOf().also { it[3 * PoseMesh.L_HIP + 2] = 0.1f }
        assertEquals(0.5f, BeautyPlanner.autoLegStart(listOf(legBody(0.5f, 0.9f), BodyData(hidden))), 1e-6f)
        // Cùng giá trị với y0 của kế hoạch khi chưa đặt legStart.
        val plan = BeautyPlanner.plan(legAnalysis(100, 0.5f, 0.8f), null, EditParams(null, mapOf(Adjust.LEG_LENGTHEN to 100f)))
        assertEquals(BeautyPlanner.autoLegStart(listOf(legBody(0.5f, 0.8f))), plan.legs!!.y0, 1e-6f)
    }

    @Test
    fun legLengthenStretchesBelowTheHipsAndKeepsHeightAndTop() {
        val n = 100
        val src = IntArray(n * n) { rgb(2 * (it / n), 0, 0) } // red = 2 * row, linear in y
        val a = legAnalysis(n, 0.5f, 0.8f)
        val plan = BeautyPlanner.plan(a, null, EditParams(null, mapOf(Adjust.LEG_LENGTHEN to 100f)))
        val legs = plan.legs!!
        assertEquals(0.5f, legs.y0, 1e-6f)
        assertEquals(0.8f, legs.ya, 1e-6f)
        assertEquals(1f + 0.13f * 0.2f / 0.3f, legs.f, 1e-5f)   // R6: room term wins over the 10% cap
        val f = legs.f
        val y1 = 50f + 30f * f
        assertEquals(null, BeautyPlanner.legHint(plan))
        val out = BeautyMath.render(src, n, n, plan)
        assertEquals(n * n, out.size)
        for (y in 0 until 50) assertEquals(src[y * n], out[y * n], "row $y above y0 changed")
        // y0 <= y < y1 = 83: source y0 + (y - y0) / f; row 72 has its centre at 72.5.
        assertEquals(2f * (50f + 22.5f / f - 0.5f), red(out[72 * n]).toFloat(), 1f)
        // y >= y1: source ya + (y - y1) (H - ya) / (H - y1); row 90 -> 80 + 7.5 * 20 / 17.
        assertEquals(2f * (80f + (90.5f - y1) * 20f / (100f - y1) - 0.5f), red(out[90 * n]).toFloat(), 1f)
        // The ankle row of the source (y = 80) lands at y1 = 83.
        assertEquals(2f * (80f + (83.5f - y1) * 20f / (100f - y1) - 0.5f), red(out[83 * n]).toFloat(), 1f)
    }

    @Test
    fun legLengthenBlockedWhenFeetTouchTheBottomGivesHint() {
        val n = 100
        val src = IntArray(n * n) { rgb(2 * (it / n), 0, 0) }
        val p = EditParams(null, mapOf(Adjust.LEG_LENGTHEN to 100f))
        val plan = BeautyPlanner.plan(legAnalysis(n, 0.5f, 0.998f), null, p)
        assertEquals(null, plan.legs)
        assertEquals("Không đủ khoảng trống dưới chân để kéo", BeautyPlanner.legHint(plan))
        assertContentEquals(src, BeautyMath.render(src, n, n, plan))
        // Nothing requested, nothing to hint.
        assertEquals(null, BeautyPlanner.legHint(BeautyPlanner.plan(legAnalysis(n, 0.5f, 0.998f), null, EditParams.DEFAULT)))
        // Room limits f below the 10% cap: f = 1 + 0.13 (1 - ya) / (ya - y0).
        val tight = BeautyPlanner.plan(legAnalysis(n, 0.5f, 0.95f), null, p).legs!!
        assertEquals(1f + 0.13f * 0.05f / 0.45f, tight.f, 1e-5f)
    }

    @Test
    fun legAnkleLineUsesLowestVisibleFootPointAndCapsFootCompression() {
        val n = 100
        val b = legBody(0.5f, 0.8f)
        // Heel (29) low at 0.9, foot index (32) invisible at 0.97: ya = 0.9.
        b.landmarks[3 * 29] = 0.4f; b.landmarks[3 * 29 + 1] = 0.9f; b.landmarks[3 * 29 + 2] = 1f
        b.landmarks[3 * 32] = 0.6f; b.landmarks[3 * 32 + 1] = 0.97f; b.landmarks[3 * 32 + 2] = 0.1f
        val a = PhotoAnalysis(imageW = n, imageH = n, faces = emptyList(), maskW = n, maskH = n, bodies = listOf(b))
        val legs = BeautyPlanner.plan(a, null, EditParams(null, mapOf(Adjust.LEG_LENGTHEN to 100f))).legs!!
        assertEquals(0.9f, legs.ya, 1e-6f)
        assertEquals(1f + 0.13f * 0.1f / 0.4f, legs.f, 1e-5f)
        // Foot compression (H - ya) / (H - y1) stays <= ~1.15 whatever the room.
        val y1 = legs.y0 + (legs.ya - legs.y0) * legs.f
        assertTrue((1f - legs.ya) / (1f - y1) <= 1.151f)
    }

    @Test
    fun legHintAlsoShowsWhenAnkleGapIsTooSmallOrLegStartIsBelowAnkles() {
        val n = 100
        val p = EditParams(null, mapOf(Adjust.LEG_LENGTHEN to 100f))
        val close = BeautyPlanner.plan(legAnalysis(n, 0.5f, 0.53f), null, p)
        assertEquals(null, close.legs)
        assertEquals("Không đủ khoảng trống dưới chân để kéo", BeautyPlanner.legHint(close))
        val late = BeautyPlanner.plan(legAnalysis(n, 0.5f, 0.8f), null, p.copy(legStart = 0.85f))
        assertEquals(null, late.legs)
        assertEquals("Không đủ khoảng trống dưới chân để kéo", BeautyPlanner.legHint(late))
        assertEquals(null, BeautyPlanner.legHint(BeautyPlanner.plan(legAnalysis(n, 0.5f, 0.53f), null, EditParams.DEFAULT)))
        // A NaN legStart counts as absent: hips decide.
        assertEquals(0.5f, BeautyPlanner.plan(legAnalysis(n, 0.5f, 0.8f), null, p.copy(legStart = Float.NaN)).legs!!.y0, 1e-6f)
    }

    @Test
    fun restoreAndPersonZeroDoNotUndoTheLegShift() {
        val n = 100
        val src = IntArray(n * n) { rgb(2 * (it / n), 0, 0) }
        val legs = LegRemap(0.5f, 0.8f, 1.1f)
        val ref = BeautyMath.render(src, n, n, BeautyPlan(emptyList(), null, 0f, 0f, FloatArray(0), FloatArray(0), 0.01f, legs = legs))
        assertTrue(ref.indices.any { ref[it] != src[it] })
        val mw = 8
        val noPerson = SkinMasks(mw, mw, ByteArray(mw * mw), ByteArray(mw * mw), ByteArray(mw * mw), ByteArray(mw * mw))
        val dots = (0..4).flatMap { gy -> (0..4).map { gx -> RestoreDot(gx / 4f, gy / 4f, 0.6f) } }
        val ops = listOf(WarpOp.Move(Vec2(0.5f, 0.7f), 0.5f, Vec2(0.05f, 0f)))
        val out = BeautyMath.render(
            src, n, n,
            BeautyPlan(ops, noPerson, 0f, 0f, FloatArray(0), FloatArray(0), 0.01f, legs = legs, restores = dots),
        )
        assertContentEquals(ref, out)
    }

    @Test
    fun opBudgetsFollowR2() {
        val n = 1000
        assertEquals(64, WarpPlanner.MAX_OPS)
        assertEquals(128, BodyWarpPlanner.MAX_OPS)
        assertEquals(64, BeautyPlanner.MAX_PUSH)
        assertTrue(WarpPlanner.MAX_OPS + BodyWarpPlanner.MAX_OPS + BeautyPlanner.MAX_PUSH <= 256)
        val many = List(200) { PushStroke(0.5f, 0.5f, 0.1f, 0.01f, 0f) }
        val a = analysis(n, SyntheticFace.frontal())
        val p = EditParams(null, mapOf(Adjust.EYE_ENLARGE to 100f, Adjust.FACE_SLIM to 100f), pushes = many)
        assertTrue(BeautyPlanner.plan(a, null, p).ops.size <= 256)
    }

    @Test
    fun legStartOverridesHipsAndDefaultsApplyWithoutBodies() {
        val n = 100
        val p = EditParams(null, mapOf(Adjust.LEG_LENGTHEN to 50f), legStart = 0.4f)
        assertEquals(0.4f, BeautyPlanner.plan(legAnalysis(n, 0.5f, 0.8f), null, p).legs!!.y0, 1e-6f)
        val none = PhotoAnalysis(imageW = n, imageH = n, faces = emptyList(), maskW = n, maskH = n)
        val d = BeautyPlanner.plan(none, null, EditParams(null, mapOf(Adjust.LEG_LENGTHEN to 100f))).legs!!
        assertEquals(0.55f, d.y0, 1e-6f)
        assertEquals(0.95f, d.ya, 1e-6f)
        assertEquals(1f + 0.13f * 0.05f / 0.4f, d.f, 1e-5f)
        // Lowest hip over all bodies, lowest ankle.
        val two = PhotoAnalysis(
            imageW = n, imageH = n, faces = emptyList(), maskW = n, maskH = n,
            bodies = listOf(legBody(0.45f, 0.7f), legBody(0.6f, 0.85f)),
        )
        val t = BeautyPlanner.plan(two, null, EditParams(null, mapOf(Adjust.LEG_LENGTHEN to 100f))).legs!!
        assertEquals(0.6f, t.y0, 1e-6f)
        assertEquals(0.85f, t.ya, 1e-6f)
    }

    @Test
    fun legShiftIsInTheMargin() {
        val plan = BeautyPlan(emptyList(), null, 0f, 0f, FloatArray(0), FloatArray(0), 0.01f, legs = LegRemap(0.5f, 0.8f, 1.1f))
        // (ya - y0)(f - 1) = 0.3 * 0.1 * 1000 = 30 px, + 2 + rho 10 + 1.
        assertTrue(plan.marginPx(1000, 1000) in 43..44, "margin ${plan.marginPx(1000, 1000)}")
        assertEquals(0f, plan(rho = 0.01f).legShiftPx(1000))
    }

    @Test
    fun restoreDotsThatCoverEverythingCancelTheWarp() {
        val n = 64
        val src = IntArray(n * n) { rgb((it * 7) % 256, (it * 13) % 256, (it * 29) % 256) }
        val ops = listOf(WarpOp.Move(Vec2(0.5f, 0.5f), 0.8f, Vec2(0.1f, 0.05f)), WarpOp.Scale(Vec2(0.3f, 0.6f), 0.4f, 0.3f))
        val moved = BeautyMath.render(src, n, n, plan(ops = ops))
        assertTrue(moved.indices.any { moved[it] != src[it] })
        val dots = ArrayList<RestoreDot>()
        for (gy in 0..4) for (gx in 0..4) dots += RestoreDot(gx / 4f, gy / 4f, 0.6f) // sum of weights >= 1 everywhere
        val restored = BeautyMath.render(
            src, n, n, BeautyPlan(ops, null, 0f, 0f, FloatArray(0), FloatArray(0), 0.01f, restores = dots),
        )
        assertContentEquals(src, restored)
        // One small dot only restores near itself.
        val one = BeautyMath.render(
            src, n, n,
            BeautyPlan(ops, null, 0f, 0f, FloatArray(0), FloatArray(0), 0.01f, restores = listOf(RestoreDot(0.5078125f, 0.5078125f, 0.05f))),
        )
        assertEquals(src[(n / 2) * n + n / 2], one[(n / 2) * n + n / 2])
        assertTrue(one.indices.any { one[it] != src[it] })
    }

    @Test
    fun pushStrokeMovesContentAlongTheStrokeAndClampsToHalfR() {
        val n = 100
        val src = IntArray(n * n) { rgb(2 * (it % n), 0, 0) } // red = 2 * column
        val a = analysis(n)
        val stroke = PushStroke(0.5f, 0.5f, 0.2f, 0.1f, 0f)
        val plan = BeautyPlanner.plan(a, null, EditParams(null, emptyMap(), pushes = listOf(stroke)))
        val op = plan.ops.single() as WarpOp.Move
        assertEquals(0.5f, op.c.x); assertEquals(0.5f, op.c.y); assertEquals(0.2f, op.r)
        assertEquals(0.1f, op.v.x, 1e-6f)
        val out = BeautyMath.render(src, n, n, plan)
        // Content is dragged toward +x: at the centre the output shows what was V to its left.
        assertEquals(80f, red(out[50 * n + 50]).toFloat(), 2f)
        assertTrue(red(out[50 * n + 50]) < red(src[50 * n + 50]))
        // Clamp: |V| = 0.5 -> 0.5 * R = 0.1; direction kept, no normalization below the cap.
        val big = BeautyPlanner.plan(a, null, EditParams(null, emptyMap(), pushes = listOf(PushStroke(0.5f, 0.5f, 0.2f, 0.3f, 0.4f))))
        val v = (big.ops.single() as WarpOp.Move).v
        assertEquals(0.1f, v.length(), 1e-6f)
        assertEquals(0.4f / 0.3f, v.y / v.x, 1e-5f)
        // At most 64 strokes.
        val many = List(80) { PushStroke(0.5f, 0.5f, 0.1f, 0.01f, 0f) }
        assertEquals(64, BeautyPlanner.plan(a, null, EditParams(null, emptyMap(), pushes = many)).ops.size)
    }

    @Test
    fun clothesSmoothingEvensWrinklesInsideTheMaskAndLeavesTheRestUntouched() {
        val n = 200
        // Nếp nhăn mờ: sọc dọc chu kỳ 5 px (vòng là áo 2,4 px). Sợi vải nhỏ hơn thì cố ý giữ lại.
        val src = IntArray(n * n) { val g = (128 + 6 * sin(2 * PI * (it % n) / 5.0)).roundToInt(); rgb(g, g, g) }
        val mw = 32
        val clothes = ByteArray(mw * mw) { if (it % mw < mw / 2) 255.toByte() else 0 }
        val m = SkinMasks(
            mw, mw, ByteArray(mw * mw), ByteArray(mw * mw), ByteArray(mw * mw), ByteArray(mw * mw) { 255.toByte() }, clothes,
        )
        fun roughness(img: IntArray, x0: Int, x1: Int): Float {
            var s = 0f
            var c = 0
            for (y in 0 until n) for (x in x0 until x1 - 1) {
                s += abs(ch(img[y * n + x], 8) - ch(img[y * n + x + 1], 8)); c++
            }
            return s / c
        }
        val p = BeautyPlan(
            emptyList(), m, 0f, 0f, FloatArray(0), FloatArray(0), 0.01f, clothes = 1f, clothesRadiusNorm = BeautyPlanner.RHO_CLOTHES,
        )
        assertTrue(!p.isIdentity)
        val out = BeautyMath.render(src, n, n, p)
        assertTrue(roughness(out, 10, 80) < 0.85f * roughness(src, 10, 80), "${roughness(out, 10, 80)} vs ${roughness(src, 10, 80)}")
        for (y in 0 until n) for (x in 110 until n) assertEquals(src[y * n + x], out[y * n + x])
        // s = 0: no effect at all.
        val off = BeautyPlan(emptyList(), m, 0f, 0f, FloatArray(0), FloatArray(0), 0.01f, clothes = 0f, clothesRadiusNorm = 0.012f)
        assertTrue(off.isIdentity)
    }

    @Test
    fun previewAndExportResolutionsAgreeWithinThreeLevels() {
        fun scene(n: Int) = IntArray(n * n) {
            val u = (it % n + 0.5f) / n
            val v = (it / n + 0.5f) / n
            val g = (110 + 80 * Math.sin(6.0 * u + 4.0 * v) * Math.cos(5.0 * v)).toInt()
            rgb(g, (g + 30 * u).toInt().coerceIn(0, 255), (g - 20 * v).toInt().coerceIn(0, 255))
        }
        val mw = 64
        val m = SkinMasks(
            mw, mw, ByteArray(mw * mw), ByteArray(mw * mw), ByteArray(mw * mw),
            ByteArray(mw * mw) { 255.toByte() }, ByteArray(mw * mw) { if (it / mw > mw / 3) 255.toByte() else 0 },
        )
        val plan = BeautyPlan(
            listOf(
                WarpOp.Move(Vec2(0.4f, 0.4f), 0.25f, Vec2(0.03f, -0.01f)),
                WarpOp.Scale(Vec2(0.7f, 0.5f), 0.2f, 0.2f),
            ),
            m, 30f, 20f, FloatArray(0), FloatArray(0), 0.015f,
            legs = LegRemap(0.5f, 0.8f, 1.1f), restores = listOf(RestoreDot(0.4f, 0.4f, 0.05f)),
            clothes = 0.8f, clothesRadiusNorm = BeautyPlanner.RHO_CLOTHES,
        )
        val big = BeautyMath.render(scene(200), 200, 200, plan)
        val small = BeautyMath.render(scene(100), 100, 100, plan)
        var sum = 0f
        for (y in 0 until 100) for (x in 0 until 100) {
            for (s in intArrayOf(16, 8, 0)) {
                var t = 0
                for (dy in 0..1) for (dx in 0..1) t += ch(big[(2 * y + dy) * 200 + 2 * x + dx], s)
                sum += abs(t / 4f - ch(small[y * 100 + x], s))
            }
        }
        val mean = sum / (100 * 100 * 3)
        assertTrue(mean <= 3f, "mean difference $mean")
    }

    private companion object {
        const val PLAN3_CHECKSUM = -100022660
    }
}
