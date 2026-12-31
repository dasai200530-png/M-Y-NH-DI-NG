package com.tetherlut.edit.beauty

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FeatureMathTest {
    private fun c(r: Int, g: Int, b: Int) = floatArrayOf(r / 255f, g / 255f, b / 255f)

    @Test
    fun `rang vang duoc bot vang va sang hon`() {
        val px = c(225, 205, 150)
        val before = px.copyOf()
        FeatureMath.teeth(px, 100f, 1f)
        val yBefore = (before[0] + before[1]) / 2 - before[2]
        val yAfter = (px[0] + px[1]) / 2 - px[2]
        assertTrue(yAfter < yBefore * 0.5f, "bớt vàng: $yBefore -> $yAfter")
        assertTrue(px[2] > before[2])
    }

    @Test
    fun `moi do va mieng toi khong doi`() {
        val lip = c(190, 80, 90)
        val copy = lip.copyOf()
        FeatureMath.teeth(lip, 100f, 1f)
        assertTrue(lip.indices.all { kotlin.math.abs(lip[it] - copy[it]) < 1e-3f })
        val dark = c(40, 20, 20)
        val d2 = dark.copyOf()
        FeatureMath.teeth(dark, 100f, 1f)
        assertTrue(dark.indices.all { kotlin.math.abs(dark[it] - d2[it]) < 1e-3f })
    }

    @Test
    fun `long trang mat sang hon va bot do`() {
        val white = c(215, 190, 185)
        val before = white.copyOf()
        FeatureMath.eyes(white, 100f, 1f)
        assertTrue(white[1] > before[1])
        assertTrue(white[0] - white[1] < before[0] - before[1])
    }

    @Test
    fun `mong mat dam mau hon`() {
        val iris = c(90, 60, 40)
        val before = iris.copyOf()
        FeatureMath.eyes(iris, 100f, 1f)
        assertTrue(iris[0] - iris[2] > before[0] - before[2])
    }

    @Test
    fun `mat na 0 thi khong doi`() {
        val px = c(225, 205, 150)
        val copy = px.copyOf()
        FeatureMath.teeth(px, 100f, 0f)
        FeatureMath.eyes(px, 100f, 0f)
        assertEquals(copy.toList(), px.toList())
    }

    @Test
    fun `mat na rang va mat duoc ve tu diem moc`() {
        val lm = FloatArray(FaceMesh.COUNT * 2)
        // Mắt phải và trong môi là hai hình vuông nhỏ; các điểm khác dồn ở góc.
        fun put(ids: IntArray, cx: Float, cy: Float, r: Float) = ids.forEachIndexed { i, id ->
            val a = 2 * Math.PI * i / ids.size
            lm[2 * id] = cx + r * kotlin.math.cos(a).toFloat()
            lm[2 * id + 1] = cy + r * kotlin.math.sin(a).toFloat()
        }
        put(FaceMesh.RIGHT_EYE, 0.3f, 0.3f, 0.05f)
        put(FaceMesh.LIPS_INNER, 0.5f, 0.7f, 0.06f)
        val cat = CategoryMask(64, 64, ByteArray(64 * 64))
        val m = SkinMask.build(cat, listOf(FaceData(lm)), 512, 512)
        fun at(plane: ByteArray, x: Float, y: Float) = plane[(y * m.h).toInt() * m.w + (x * m.w).toInt()].toInt() and 0xFF
        assertTrue(at(m.eyes, 0.3f, 0.3f) > 200)
        assertTrue(at(m.teeth, 0.5f, 0.7f) > 200)
        assertEquals(0, at(m.teeth, 0.3f, 0.3f))
        assertEquals(0, at(m.eyes, 0.9f, 0.1f))
    }
}
