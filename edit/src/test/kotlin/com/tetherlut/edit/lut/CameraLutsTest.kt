package com.tetherlut.edit.lut

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CameraLutsTest {
    private val all = CameraLuts.packs.flatMap { it.luts }
    private val colour = CameraLuts.packs.filter { it.groupName != "Đen trắng" }.flatMap { it.luts }

    private fun CubeLut.of(r: Int, g: Int, b: Int): FloatArray = FloatArray(3).also { sample(r / 255f, g / 255f, b / 255f, it) }
    private fun lut(name: String) = all.first { it.first == name }.second
    private fun u(c: FloatArray) = (2 * c[0] - c[1] - c[2]) / 2
    private fun v(c: FloatArray) = sqrt(3f) / 2 * (c[1] - c[2])
    private fun hue(c: FloatArray) = (Math.toDegrees(atan2(v(c), u(c)).toDouble()).toFloat() + 360f) % 360f
    private fun chroma(c: FloatArray) = hypot(u(c), v(c))
    private fun luma(c: FloatArray) = .2126f * c[0] + .7152f * c[1] + .0722f * c[2]
    private fun f(r: Int, g: Int, b: Int) = floatArrayOf(r / 255f, g / 255f, b / 255f)

    @Test
    fun `du nhom, ten khong trung, deu noi la kieu cua hang nao`() {
        assertEquals(28, all.size)
        assertEquals(28, all.map { it.first }.toSet().size)
        assertTrue(all.all { (n, _) -> listOf("kiểu Fuji", "kiểu Leica", "kiểu Canon").any { n.endsWith(it) } })
        assertEquals(CameraLuts.packs.size, CameraLuts.packs.map { it.groupId }.toSet().size)
        // Nhóm nào cũng có đủ ba hãng để so với nhau.
        for (p in CameraLuts.packs.filter { it.groupName != "Đen trắng" }) for (b in listOf("Fuji", "Leica", "Canon")) {
            if (p.groupName == "Đêm, trong nhà" && b == "Leica") continue
            assertTrue(p.luts.any { it.first.endsWith(b) }, "${p.groupName} thiếu $b")
        }
        assertTrue(all.all { (_, l) -> l.data.all { it in 0f..1f } })
    }

    @Test
    fun `kieu nao cung nhin ra duoc va khong kieu nao giong het kieu khac`() {
        val rnd = Random(4)
        val px = List(400) { Triple(rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256)) }
        fun gap(a: (Triple<Int, Int, Int>) -> FloatArray, b: (Triple<Int, Int, Int>) -> FloatArray) =
            px.map { p -> val x = a(p); val y = b(p); (0..2).maxOf { abs(x[it] - y[it]) } }.average()
        for ((n, l) in all) assertTrue(gap({ l.of(it.first, it.second, it.third) }, { f(it.first, it.second, it.third) }) > .02, n)
        for (i in all.indices) for (j in 0 until i) {
            val d = gap({ all[i].second.of(it.first, it.second, it.third) }, { all[j].second.of(it.first, it.second, it.third) })
            assertTrue(d > .012, "${all[i].first} gần như ${all[j].first}: $d")
        }
    }

    @Test
    fun `da nguoi giu tong tu nhien`() {
        val skins = listOf(Triple(255, 219, 196), Triple(224, 172, 145), Triple(198, 134, 104), Triple(141, 85, 60), Triple(92, 56, 41))
        for ((n, l) in colour) for ((r, g, b) in skins) {
            val after = l.of(r, g, b)
            val before = f(r, g, b)
            assertTrue(hue(after) in 4f..46f, "$n đưa da ($r,$g,$b) tới sắc ${hue(after)}")
            assertTrue(abs(luma(after) - luma(before)) < .11f, "$n đổi sáng da ($r,$g,$b)")
            assertTrue(chroma(after) / chroma(before) in .5f..1.45f, "$n: da ($r,$g,$b) đậm nhạt ${chroma(after) / chroma(before)}")
        }
    }

    @Test
    fun `day xam tang deu, hai dau khong am, chuyen sac muot`() {
        for ((n, l) in all) {
            var last = -1f
            for (i in 0..255) {
                val y = luma(l.of(i, i, i))
                assertTrue(y >= last - 1e-4f, "$n: xám $i tối hơn mức trước")
                last = y
            }
            for (i in listOf(0, 255)) l.of(i, i, i).let { assertTrue(it.max() - it.min() < .015f, "$n ám màu ở $i") }
            for (h in 0 until 360) {
                fun at(k: Int) = java.awt.Color.getHSBColor(k / 360f, .6f, .75f).let { l.of(it.red, it.green, it.blue) }
                val a = at(h)
                val b = at(h + 1)
                for (c in 0..2) assertTrue(abs(a[c] - b[c]) < .035f, "$n gãy ở sắc $h")
            }
        }
    }

    /** Đúng các điểm hãng mô tả cho từng kiểu. */
    @Test
    fun `dung chat cua tung kieu`() {
        val sky = f(110, 160, 215)
        val leaf = f(82, 120, 48)
        val skin = f(224, 172, 145)
        fun CubeLut.on(c: FloatArray) = FloatArray(3).also { sample(c[0], c[1], c[2], it) }
        // Velvia rực và tương phản; Provia vừa phải.
        assertTrue(chroma(lut("Velvia kiểu Fuji").on(sky)) > 1.25f * chroma(sky))
        assertTrue(chroma(lut("Velvia kiểu Fuji").on(leaf)) > chroma(lut("Provia kiểu Fuji").on(leaf)))
        // Classic Chrome dịu màu, trời ngả lơ; Eterna phẳng và nhạt.
        assertTrue(chroma(lut("Classic Chrome kiểu Fuji").on(leaf)) < .8f * chroma(leaf))
        assertTrue(hue(lut("Classic Chrome kiểu Fuji").on(sky)) < hue(sky) - 5f)
        lut("Eterna kiểu Fuji").let { l ->
            assertTrue(luma(l.of(200, 200, 200)) - luma(l.of(60, 60, 60)) < 140 / 255f * .95f)
            assertTrue(l.of(0, 0, 0)[0] > .02f)
        }
        // Canon chân dung: da sáng và hồng hơn. Phong cảnh: lam sâu, lục sáng và tươi.
        lut("Chân dung kiểu Canon").on(skin).let {
            assertTrue(luma(it) > luma(skin) + .02f)
            assertTrue(hue(it) < hue(skin) - 3f)
        }
        lut("Phong cảnh kiểu Canon").let {
            assertTrue(luma(it.on(sky)) < luma(sky))
            assertTrue(chroma(it.on(leaf)) > 1.15f * chroma(leaf))
        }
        // Leica: Teal đưa lam về lơ, Brass ấm vùng sáng, Bleach nhạt và lạnh, Eternal đậm hơn Classic.
        assertTrue(hue(lut("Teal kiểu Leica").on(sky)) < hue(sky) - 10f)
        lut("Brass kiểu Leica").of(200, 200, 200).let { assertTrue(it[0] - it[2] > .04f) }
        lut("Bleach kiểu Leica").let {
            assertTrue(chroma(it.on(leaf)) < .7f * chroma(leaf))
            assertTrue(it.of(180, 180, 180)[2] > it.of(180, 180, 180)[0])
        }
        assertTrue(chroma(lut("Eternal kiểu Leica").on(leaf)) > chroma(lut("Classic kiểu Leica").on(leaf)))
        for (n in listOf("ACROS kiểu Fuji", "Monochrom kiểu Leica")) lut(n).of(200, 60, 40).let { assertTrue(it.max() - it.min() < .004f, n) }
        lut("Blue kiểu Leica").of(110, 110, 110).let { assertTrue(it[2] - it[0] > .1f) }
    }

    /** Lưới 25 nút phải bám sát công thức, không tạo sai số nhìn thấy được. */
    @Test
    fun `luoi 25 nut du min`() {
        val rnd = Random(9)
        val fine = Look(contrast = .3f, sat = 1.2f, bands = listOf(Band(110f, 55f, sat = 1.15f, light = -.03f), Band(220f, 50f, turn = -20f, sat = 1.2f, light = -.06f)))
        val lut = fine.lut("x", 25)
        val o = FloatArray(3)
        var sum = 0.0
        repeat(4000) {
            val r = rnd.nextFloat(); val g = rnd.nextFloat(); val b = rnd.nextFloat()
            lut.sample(r, g, b, o)
            val w = LookEngine.apply(fine, r, g, b)
            sum += (0..2).maxOf { abs(o[it] - w[it].coerceIn(0f, 1f)) }
        }
        assertTrue(sum / 4000 < .004, "sai trung bình ${sum / 4000}")
    }
}
