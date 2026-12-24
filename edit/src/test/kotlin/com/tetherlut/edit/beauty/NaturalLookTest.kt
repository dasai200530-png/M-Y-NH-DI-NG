package com.tetherlut.edit.beauty

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.PushStroke
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Đợt 1: làm đẹp không được làm nhòe. Đo phần chi tiết nhỏ (bộ lọc Laplace) còn lại trên vân da giả lập. */
class NaturalLookTest {
    private val n = 800

    private fun grey(v: Int) = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
    private fun lum(c: Int) = (c shr 8) and 0xFF

    /** Vân nhỏ làm mềm nhẹ như ảnh máy ảnh, không phải nhiễu trắng. */
    private val texture: IntArray by lazy {
        val rnd = Random(3)
        val r = FloatArray(n * n) { rnd.nextFloat() - 0.5f }
        IntArray(n * n) { i ->
            val x = (i % n).coerceIn(1, n - 2)
            val y = (i / n).coerceIn(1, n - 2)
            var s = 0f
            for (dy in -1..1) for (dx in -1..1) {
                s += r[(y + dy) * n + x + dx] * (if (dx == 0) 2 else 1) * (if (dy == 0) 2 else 1) / 16f
            }
            grey((150 + s * 90).roundToInt().coerceIn(0, 255))
        }
    }

    private fun detail(img: IntArray, at: (Int) -> Boolean): Double {
        var s = 0.0
        var c = 0
        for (y in 2 until n - 2) for (x in 2 until n - 2) {
            val i = y * n + x
            if (!at(i)) continue
            val v = 4 * lum(img[i]) - lum(img[i - 1]) - lum(img[i + 1]) - lum(img[i - n]) - lum(img[i + n])
            s += v.toDouble() * v
            c++
        }
        assertTrue(c > 500, "vùng đo quá nhỏ: $c")
        return sqrt(s / c)
    }

    private fun plan(p: EditParams): BeautyPlan {
        val a = PhotoAnalysis(imageW = n, imageH = n, faces = listOf(SyntheticFace.frontal()), maskW = 8, maskH = 8)
        return BeautyPlanner.plan(a, CategoryMask(8, 8, ByteArray(64) { 3 }), p)
    }

    /** Tỉ lệ chi tiết còn lại ở các điểm thật sự bị dời. */
    private fun keptWhereMoved(p: EditParams): Double {
        val plan = plan(p)
        val out = BeautyMath.render(texture, n, n, plan)
        val ops = plan.pixelOps(n, n)
        val d = FloatArray(2)
        val moved = BooleanArray(n * n) { i ->
            BeautyMath.sourcePoint(i % n + 0.5f, i / n + 0.5f, n, n, ops, plan.legs, emptyList(), plan.masks, d)
            hypot(d[0], d[1]) > 0.3f
        }
        return detail(out) { moved[it] } / detail(texture) { moved[it] }
    }

    @Test
    fun warpKeepsFineDetail() {
        val slim = keptWhereMoved(EditParams(null, mapOf(Adjust.FACE_SLIM to 50f)))
        assertTrue(slim >= 0.93, "gọn mặt 50 còn ${(slim * 100).roundToInt()} % nét")
        val eye = keptWhereMoved(EditParams(null, mapOf(Adjust.EYE_ENLARGE to 50f)))
        assertTrue(eye >= 0.88, "mắt to 50 còn ${(eye * 100).roundToInt()} % nét")
        val push = keptWhereMoved(EditParams(null, emptyMap(), pushes = listOf(PushStroke(.5f, .5f, .1f, .03f, .017f))))
        assertTrue(push >= 0.93, "cọ đẩy còn ${(push * 100).roundToInt()} % nét")
    }

    @Test
    fun skinSmoothingKeepsPoresButEvensBlotches() {
        val p = plan(EditParams(null, mapOf(Adjust.SKIN_SMOOTH to 100f)))
        val kept = detail(BeautyMath.render(texture, n, n, p)) { true } / detail(texture) { true }
        assertTrue(kept >= 0.93, "mịn da 100 còn ${(kept * 100).roundToInt()} % vân")
        // Vết loang cỡ vài lần bán kính làm mịn vẫn phải nhạt đi như trước.
        val period = 4 * p.radiusPx(n, n)
        val blotch = IntArray(n * n) { grey((150 + 10 * sin(2 * PI * (it % n) / period)).roundToInt()) }
        val out = BeautyMath.render(blotch, n, n, p)
        val row = (n / 4 until n / 2).map { lum(out[(n / 2) * n + it]) }
        assertTrue(row.max() - row.min() <= 16, "vết loang 20 còn ${row.max() - row.min()}")
    }

    /** Người là dải dọc giữa ảnh; bóp hai mép vào ở lực tối đa. */
    @Test
    fun slimmingDoesNotSmearTheSilhouette() {
        val cat = CategoryMask(n, n, ByteArray(n * n) { if (it % n in 280 until 520) 4 else 0 })
        val masks = SkinMask.build(cat, emptyList(), n, n)
        val v = 0.035f * 240 // mức 100 của Eo thon trên người rộng 240 px
        val ops = listOf(
            WarpOp.Move(Vec2(280f, 400f), 84f, Vec2(v, 0f), gated = true),
            WarpOp.Move(Vec2(520f, 400f), 84f, Vec2(-v, 0f), gated = true),
        )
        val d = FloatArray(2)
        fun q(x: Int): Float {
            BeautyMath.sourcePoint(x + 0.5f, 400.5f, n, n, ops, null, emptyList(), masks, d)
            return x + d[0]
        }
        // q'(x) = độ giãn: 1 là nguyên, 0 là một điểm ảnh bị kéo dài thành vệt, âm là lặp ngược.
        val worst = (150 until 650).minOf { q(it + 1) - q(it) }
        assertTrue(worst >= 0.5f, "sát mép ảnh bị kéo giãn, độ giãn nhỏ nhất $worst")
        // Mép người vẫn vào đủ, nền ngoài dải 3 % vẫn đứng yên.
        assertEquals(280f - v, q(280), 0.6f)
        for (x in 0 until 280 - (0.03f * n).toInt() - 2) assertEquals(x.toFloat(), q(x), 0.02f)
    }

    @Test
    fun stillPixelsAreBitExact() {
        val p = plan(EditParams(null, mapOf(Adjust.EYE_ENLARGE to 100f)))
        val out = BeautyMath.render(texture, n, n, p)
        for (x in 0 until n) for (y in intArrayOf(5, n - 5)) assertEquals(texture[y * n + x], out[y * n + x])
    }
}
