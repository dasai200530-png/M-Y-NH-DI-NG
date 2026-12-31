package com.tetherlut.edit.colormatch

import com.tetherlut.edit.lut.BuiltInLuts
import com.tetherlut.edit.lut.CubeLut
import com.tetherlut.edit.lut.NatureLuts
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ColorMatchTest {
    private class Part(val r: Int, val g: Int, val b: Int, val share: Float)

    /** Cảnh giả: các mảng màu có chỗ sáng chỗ tối và nhiễu, như bảng màu của một tấm ảnh thật. */
    private fun scene(seed: Int, vararg parts: Part): IntArray {
        val rnd = Random(seed)
        return parts.flatMap { p ->
            List((p.share * 6000).toInt()) {
                val k = 0.35f + 0.75f * sqrt(rnd.nextFloat())
                fun c(v: Int) = (v * k + rnd.nextInt(-8, 9)).roundToInt().coerceIn(0, 255)
                argb(c(p.r), c(p.g), c(p.b))
            }
        }.toIntArray()
    }

    private fun argb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    private val scenes = mapOf(
        "phố" to scene(
            1, Part(222, 172, 145, .15f), Part(40, 32, 30, .1f), Part(150, 150, 150, .3f), Part(240, 240, 238, .1f),
            Part(70, 95, 150, .1f), Part(90, 125, 60, .12f), Part(95, 95, 98, .13f),
        ),
        "núi" to scene(2, Part(125, 170, 225, .3f), Part(85, 120, 55, .35f), Part(130, 105, 80, .15f), Part(238, 240, 243, .2f)),
        "quán" to scene(
            3, Part(140, 100, 70, .35f), Part(235, 228, 212, .25f), Part(226, 176, 150, .1f), Part(45, 40, 38, .15f),
            Part(180, 40, 40, .05f), Part(80, 120, 60, .05f), Part(170, 170, 172, .05f),
        ),
        "biển" to scene(4, Part(130, 180, 230, .3f), Part(50, 140, 160, .25f), Part(220, 200, 165, .2f), Part(222, 172, 145, .07f), Part(243, 244, 244, .18f)),
    )

    private val grades: Map<String, CubeLut> = (NatureLuts.all + BuiltInLuts.all).toMap()
        .filterKeys { it in setOf("Hoàng hôn", "Bình minh", "Sương núi", "Trời sao", "Mùa thu", "Film nhạt", "Tương phản cao", "Mát lạnh") }

    private fun apply(lut: CubeLut, px: IntArray): IntArray {
        val o = FloatArray(3)
        return IntArray(px.size) {
            lut.sample(((px[it] shr 16) and 255) / 255f, ((px[it] shr 8) and 255) / 255f, (px[it] and 255) / 255f, o)
            argb((o[0] * 255).roundToInt(), (o[1] * 255).roundToInt(), (o[2] * 255).roundToInt())
        }
    }

    private fun lab(p: Int) = FloatArray(3).also {
        ColorTransfer.srgbToLab(((p shr 16) and 255) / 255f, ((p shr 8) and 255) / 255f, (p and 255) / 255f, it)
    }

    private fun gap(x: FloatArray, y: FloatArray) =
        sqrt((x[0] - y[0]) * (x[0] - y[0]) + (x[1] - y[1]) * (x[1] - y[1]) + (x[2] - y[2]) * (x[2] - y[2]))

    private fun far(a: IntArray, b: IntArray): Float {
        var s = 0.0
        for (i in a.indices) {
            s += gap(lab(a[i]), lab(b[i])).toDouble()
        }
        return (s / a.size).toFloat()
    }

    /** Cách cũ: chỉ khớp trung bình và độ lệch chuẩn của cả ảnh trong Lab (Reinhard). */
    private fun oldWay(source: IntArray, target: IntArray): IntArray {
        fun stats(px: IntArray): Pair<FloatArray, FloatArray> {
            val l = px.map { lab(it) }.filter { it[0] in 3f..97f }
            val m = FloatArray(3) { c -> l.map { it[c] }.average().toFloat() }
            return m to FloatArray(3) { c -> sqrt(l.map { (it[c] - m[c]) * (it[c] - m[c]) }.average()).toFloat() }
        }
        val (ms, ss) = stats(source)
        val (mt, st) = stats(target)
        val o = FloatArray(3)
        return IntArray(source.size) {
            val x = lab(source[it])
            for (c in 0..2) x[c] = mt[c] + (x[c] - ms[c]) * (st[c] / ss[c]).coerceIn(.5f, 2f)
            ColorTransfer.labToSrgb(x[0], x[1], x[2], o)
            argb((o[0] * 255).roundToInt().coerceIn(0, 255), (o[1] * 255).roundToInt().coerceIn(0, 255), (o[2] * 255).roundToInt().coerceIn(0, 255))
        }
    }

    private fun match(source: IntArray, target: IntArray) = ColorMatch.bake(ColorMatch.profile(source), ColorMatch.profile(target), "m")

    /**
     * Biết trước đáp án: chỉnh cảnh B bằng kiểu màu G rồi lấy làm mẫu cho cảnh A chưa chỉnh. Kết quả đúng nhất là A chỉnh
     * bằng chính G, dù hai cảnh khác nhau.
     */
    @Test
    fun `gan voi kieu mau that cua anh mau hon han cach cu, du hai canh khac nhau`() {
        var now = 0f
        var old = 0f
        var plain = 0f
        var n = 0
        for ((gn, g) in grades) {
            var a1 = 0f; var a2 = 0f; var a3 = 0f; var k = 0
            for ((sn, s) in scenes) for ((rn, r) in scenes) if (sn != rn) {
                val want = apply(g, s)
                val ref = apply(g, r)
                a1 += far(apply(match(s, ref), s), want)
                a2 += far(oldWay(s, ref), want)
                a3 += far(s, want)
                k++
            }
            println("MEASURE_$gn moi ${a1 / k} cu ${a2 / k} khong lam gi ${a3 / k}")
            now += a1; old += a2; plain += a3; n += k
        }
        println("MEASURE_TB moi ${now / n} cu ${old / n} khong lam gi ${plain / n}")
        assertTrue(now < 0.6f * old, "mới ${now / n}, cũ ${old / n}")
    }

    @Test
    fun `cung canh thi sat dap an`() {
        for ((gn, g) in grades) for ((sn, s) in scenes) {
            val want = apply(g, s)
            val got = far(apply(match(s, want), s), want)
            val none = far(s, want)
            println("MEASURE_cung $gn $sn $got / $none")
            assertTrue(got < maxOf(0.85f * none, 3.5f), "$gn $sn: $got, chưa làm gì $none")
        }
    }

    @Test
    fun `lay mau tu chinh no thi giu nguyen`() {
        for ((n, s) in scenes) assertTrue(far(apply(match(s, s), s), s) < 1f, n)
        assertEquals(33, ColorMatch.bake(ColorMatch.profile(IntArray(0)), ColorMatch.profile(IntArray(0)), "x").size)
    }

    @Test
    fun `da nguoi khong bi nhuom, ke ca mau toan la hay toan bien`() {
        val skins = listOf(argb(255, 219, 196), argb(224, 172, 145), argb(198, 134, 104), argb(141, 85, 60))
        val refs = scenes + mapOf(
            "toàn lá" to scene(5, Part(60, 110, 40, .6f), Part(90, 140, 60, .4f)),
            "toàn biển" to scene(6, Part(20, 110, 150, .6f), Part(60, 160, 190, .4f)),
            "đêm" to scene(7, Part(20, 24, 40, .8f), Part(255, 170, 80, .2f)),
        )
        for ((rn, r) in refs) {
            val out = apply(match(scenes.getValue("phố"), r), skins.toIntArray())
            for (i in skins.indices) {
                val a = lab(skins[i])
                val b = lab(out[i])
                val h = Math.toDegrees(atan2(b[2], b[1]).toDouble())
                println("MEASURE_da $rn $i sac $h tu ${Math.toDegrees(atan2(a[2], a[1]).toDouble())} dam ${hypot(b[1], b[2]) / hypot(a[1], a[2])}")
                assertTrue(h in 15.0..85.0, "$rn: da $i thành sắc $h")
                assertTrue(hypot(b[1], b[2]) / hypot(a[1], a[2]) in 0.45f..1.6f, "$rn: da $i đậm nhạt quá")
            }
        }
    }

    @Test
    fun `day xam tang deu, khong gay bac, khong bet`() {
        for ((sn, s) in scenes) for ((gn, g) in grades) for ((rn, r) in scenes) {
            val lut = match(s, apply(g, r))
            assertTrue(lut.data.all { it in 0f..1f })
            var last = -1f
            var step = 0f
            val o = FloatArray(3)
            for (i in 0..255) {
                lut.sample(i / 255f, i / 255f, i / 255f, o)
                val y = lab(argb((o[0] * 255).roundToInt(), (o[1] * 255).roundToInt(), (o[2] * 255).roundToInt()))[0]
                val fine = .2126f * o[0] + .7152f * o[1] + .0722f * o[2]
                assertTrue(fine >= last - 1e-4f, "$sn, $gn $rn: mức $i tối lại")
                if (i > 0) step = maxOf(step, fine - last)
                last = fine
                if (i == 0) assertTrue(y < 16f)
                if (i == 255) assertTrue(y > 86f, "trắng còn $y")
            }
            assertTrue(step < 0.0125f, "$sn, $gn $rn: nhảy bậc $step")
        }
    }

    /** Hai màu sát nhau ra hai màu sát nhau, để trời và da chuyển sắc êm. */
    @Test
    fun `chuyen sac muot quanh vong mau`() {
        for ((sn, s) in scenes) for (rn in scenes.keys) {
            val lut = match(s, apply(grades.getValue("Hoàng hôn"), scenes.getValue(rn)))
            for (sat in listOf(.15f, .4f, .7f)) for (h in 0 until 360) {
                fun at(k: Int): Pair<FloatArray, FloatArray> {
                    val c = java.awt.Color.HSBtoRGB(k / 360f, sat, .75f)
                    val o = FloatArray(3)
                    lut.sample(((c shr 16) and 255) / 255f, ((c shr 8) and 255) / 255f, (c and 255) / 255f, o)
                    return lab(c) to FloatArray(3).also { ColorTransfer.srgbToLab(o[0], o[1], o[2], it) }
                }
                // So với bước gốc: hai màu sát nhau trong ảnh thì sau khi đổi vẫn sát nhau, tính theo mắt nhìn (Lab).
                val a = at(h)
                val b = at(h + 1)
                assertTrue(gap(a.second, b.second) < 2f * gap(a.first, b.first) + 1.8f, "$sn $rn sắc $h độ đậm $sat: ${gap(a.second, b.second)} từ ${gap(a.first, b.first)}")
            }
        }
    }
}
