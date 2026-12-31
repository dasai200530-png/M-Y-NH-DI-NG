package com.tetherlut.edit.lut

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NatureLutsTest {
    private fun CubeLut.of(r: Int, g: Int, b: Int): FloatArray = FloatArray(3).also { sample(r / 255f, g / 255f, b / 255f, it) }

    private fun hue(c: FloatArray): Float =
        (Math.toDegrees(atan2(sqrt(3.0) / 2 * (c[1] - c[2]), (2.0 * c[0] - c[1] - c[2]) / 2)).toFloat() + 360f) % 360f

    private fun luma(c: FloatArray) = .2126f * c[0] + .7152f * c[1] + .0722f * c[2]
    private fun lut(name: String) = NatureLuts.all.first { it.first == name }.second

    @Test fun duMuoiKieuKhacNhau() {
        val all = NatureLuts.all
        assertEquals(10, all.size)
        assertEquals(10, all.map { it.first }.toSet().size)
        all.forEach { (n, l) ->
            assertEquals(33, l.size, n)
            assertTrue(l.data.all { it in 0f..1f }, n)
        }
        // Mỗi kiểu phải nhìn ra được: lá và trời đổi ít nhất chừng này so với ảnh gốc.
        val leaf = Triple(82, 120, 48)
        val sky = Triple(110, 160, 215)
        for ((n, l) in all) {
            val change = listOf(leaf, sky).maxOf { (r, g, b) ->
                val o = l.of(r, g, b)
                maxOf(abs(o[0] - r / 255f), abs(o[1] - g / 255f), abs(o[2] - b / 255f))
            }
            assertTrue(change > .03f, "$n chỉ đổi $change")
        }
    }

    @Test fun mauDaGiuTong() {
        val skins = listOf(Triple(255, 219, 196), Triple(224, 172, 145), Triple(198, 134, 104), Triple(141, 85, 60), Triple(92, 56, 41))
        for ((n, l) in NatureLuts.all) for ((r, g, b) in skins) {
            val before = floatArrayOf(r / 255f, g / 255f, b / 255f)
            val after = l.of(r, g, b)
            val turned = abs((hue(after) - hue(before) + 540f) % 360f - 180f)
            assertTrue(turned < 14f, "$n xoay màu da ($r,$g,$b) $turned độ")
            assertTrue(hue(after) in 5f..45f, "$n đưa da ($r,$g,$b) tới sắc ${hue(after)}")
            assertTrue(abs(luma(after) - luma(before)) < .09f, "$n đổi sáng da ($r,$g,$b)")
        }
    }

    @Test fun dayXamTangDeuVaHaiDauKhongAm() {
        for ((n, l) in NatureLuts.all) {
            var last = -1f
            for (i in 0..255) {
                val y = luma(l.of(i, i, i))
                assertTrue(y >= last - 1e-4f, "$n: xám $i tối hơn mức trước")
                last = y
            }
            for (i in listOf(0, 255)) l.of(i, i, i).let { assertTrue(it.max() - it.min() < .015f, "$n ám màu ở $i") }
        }
    }

    /** Dải chuyển sắc của trời không bị gãy: hai mức màu kề nhau không nhảy quá xa. */
    @Test fun chuyenSacMuot() {
        for ((n, l) in NatureLuts.all) for (hueStep in 0 until 360) {
            fun at(h: Int): FloatArray {
                val c = java.awt.Color.getHSBColor(h / 360f, .6f, .75f)
                return l.of(c.red, c.green, c.blue)
            }
            val a = at(hueStep)
            val b = at(hueStep + 1)
            for (ch in 0..2) assertTrue(abs(a[ch] - b[ch]) < .035f, "$n gãy ở sắc $hueStep")
        }
    }

    @Test fun dungYTungKieu() {
        val leaf = floatArrayOf(82 / 255f, 120 / 255f, 48 / 255f)
        assertTrue(hue(lut("Rừng xanh").of(82, 120, 48)) > hue(leaf) + 6f, "lá phải xanh sâu hơn")
        assertTrue(hue(lut("Mùa thu").of(82, 120, 48)) < 60f, "lá phải ngả vàng cam")
        assertTrue(luma(lut("Trời xanh").of(110, 160, 215)) < .6f, "trời phải đậm hơn")
        assertTrue(hue(lut("Biển trong").of(60, 140, 190)) < 200f, "biển phải ngả ngọc")
        val sun = lut("Hoàng hôn").of(200, 200, 200)
        assertTrue(sun[0] - sun[2] > .04f, "vùng sáng phải ấm")
        val fog = lut("Sương núi").of(0, 0, 0)
        assertTrue(fog[0] > .04f, "vùng tối phải được nâng")
    }
}
