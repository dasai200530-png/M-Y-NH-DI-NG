package com.tetherlut.edit.effects

import com.tetherlut.edit.EditJson
import com.tetherlut.edit.EditParams
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class LocalShapesTest {
    private fun w(m: LocalMask, u: Float, v: Float, aspect: Float = 1.5f) =
        LocalMath.weight(m, u, v, aspect, LocalRaster.of(listOf(m), 1500, 1000), 0)

    private fun line(mode: StrokeMode, r: Float, vararg uv: Float) = assertNotNull(LocalStroke.of(mode, r, uv))

    @Test
    fun `chu nhat phu ca goc ma elip va hinh thoi khong phu`() {
        val box = LocalMask.newShape(LocalKind.RECT, 1.5f).copy(feather = 0.1f)
        val u = 0.5f + box.bx * 0.8f
        val v = 0.5f + box.by * 0.8f
        assertEquals(1f, w(box, u, v))
        assertEquals(0f, w(box.copy(kind = LocalKind.RADIAL), u, v))
        assertEquals(0f, w(box.copy(kind = LocalKind.DIAMOND), u, v))
        assertEquals(1f, w(box.copy(kind = LocalKind.DIAMOND), 0.5f + box.bx * 0.4f, 0.5f + box.by * 0.4f))
        assertEquals(0f, w(box, 0.5f + box.bx * 1.05f, 0.5f))
    }

    @Test
    fun `xoay theo goc that tren anh, khong bi meo vi anh khong vuong`() {
        val m = LocalMask(LocalKind.RECT, 0.5f, 0.5f, 0.3f, 0.05f, feather = 0.05f, angle = 90f)
        // Nửa dài 0.3 x 1.5 = 0.45 chiều cao ảnh, xoay 90 độ thì nằm dọc.
        assertEquals(1f, w(m, 0.5f, 0.5f + 0.4f))
        assertEquals(0f, w(m, 0.5f + 0.2f, 0.5f))
        val tilt = m.copy(angle = 45f)
        assertEquals(1f, w(tilt, 0.5f + 0.2f / 1.5f, 0.5f + 0.2f))
        assertEquals(0f, w(tilt, 0.5f + 0.2f / 1.5f, 0.5f - 0.2f))
    }

    @Test
    fun `vet thang doi xung hai ben tam`() {
        val m = LocalMask.newBand()
        assertEquals(1f, w(m, 0.02f, 0.5f))
        assertEquals(0f, w(m, 0.98f, 0.66f))
        assertEquals(w(m, 0.3f, 0.6f), w(m, 0.7f, 0.4f), 1e-5f)
        assertTrue(w(m, 0.3f, 0.6f) in 0.05f..0.95f)
    }

    @Test
    fun `to nhieu vet chong nhau thi ben trong deu, khong lo soc co`() {
        // Tô kín một ô bằng các vệt cách nhau 1,5 lần bán kính.
        val strokes = (0..8).map { k -> line(StrokeMode.PAINT, 0.04f, 0.3f, 0.3f + k * 0.06f, 0.7f, 0.3f + k * 0.06f) }
        val m = LocalMask.newDrawn().copy(strokes = strokes, feather = 1f, exposure = 50f)
        for (i in 0..60) assertTrue(w(m, 0.5f, 0.35f + i * 0.006f) > 0.995f, "soc o ${0.35f + i * 0.006f}")
        assertEquals(0f, w(m, 0.5f, 0.15f))
        assertEquals(0f, w(m, 0.9f, 0.5f))
        // Mép chuyển dần chứ không gãy bậc.
        var last = 0f
        for (i in 0..100) {
            val x = w(m, 0.5f, 0.22f + i * 0.001f)
            assertTrue(x >= last - 0.004f && x - last < 0.06f, "$last -> $x")
            last = x
        }
    }

    @Test
    fun `khoanh vong lay ca ben trong va tay bo bot`() {
        val loop = line(StrokeMode.FILL, 0.02f, 0.2f, 0.2f, 0.8f, 0.2f, 0.8f, 0.8f, 0.2f, 0.8f)
        val m = LocalMask.newDrawn().copy(strokes = listOf(loop), exposure = 50f)
        assertEquals(1f, w(m, 0.5f, 0.5f))
        assertEquals(0f, w(m, 0.1f, 0.5f))
        val erased = m.copy(strokes = m.strokes + line(StrokeMode.ERASE, 0.05f, 0.5f, 0.5f))
        assertEquals(0f, w(erased, 0.5f, 0.5f))
        assertEquals(1f, w(erased, 0.3f, 0.3f))
        assertEquals(1f, w(erased.copy(invert = true), 0.5f, 0.5f))
    }

    @Test
    fun `doi vung ve khong phai ve lai luoi, to sat mep van du`() {
        val m = LocalMask.newDrawn().copy(strokes = listOf(line(StrokeMode.PAINT, 0.1f, 0f, 0f, 1f, 0f)), exposure = 50f)
        assertEquals(1f, w(m, 0.5f, 0f))
        val moved = m.moved(0f, 0.3f)
        assertEquals(1f, w(moved, 0.5f, 0.3f))
        assertSame(LocalRaster.of(listOf(m), 1500, 1000), LocalRaster.of(listOf(moved.copy(feather = 0.1f)), 1500, 1000))
        assertNull(LocalRaster.of(listOf(LocalMask.newBand()), 1500, 1000))
        assertTrue(!LocalMask.newDrawn().copy(exposure = 50f).active)
    }

    @Test
    fun `net ve ghi gon, doc lai dung cho`() {
        val pts = FloatArray(4000) { (it % 97) / 97f }
        val s = line(StrokeMode.PAINT, 0.05f, *pts)
        assertEquals(4 * LocalStroke.MAX_POINTS, s.path.length)
        assertTrue(abs(s.points()[0] - pts[0]) < 3e-4f)
        assertTrue(abs(s.points().last() - pts.last()) < 3e-4f)
        assertNull(LocalStroke.of(StrokeMode.PAINT, 0.05f, FloatArray(0)))
        val m = LocalMask.newDrawn().copy(strokes = listOf(s), hue = 40f)
        assertEquals(m, EditJson.decodeFromString(LocalMask.serializer(), EditJson.encodeToString(LocalMask.serializer(), m)))
        // Tệp lạ: ký tự không hợp lệ không làm sập.
        LocalStroke(StrokeMode.FILL, 0.1f, "!!!!????abc").points()
    }

    private fun run(m: LocalMask, w: Float, vararg c: Float) = c.also { LocalMath.apply(it, m, w) }
    private fun luma(c: FloatArray) = 0.2126f * c[0] + 0.7152f * c[1] + 0.0722f * c[2]
    private val base = LocalMask.newLinear()

    @Test
    fun `phu mau giu do sang, xam cung an mau, den trang thi khong`() {
        val red = base.copy(color = 100f, colorHue = 0f)
        val grey = run(red, 1f, 0.5f, 0.5f, 0.5f)
        assertEquals(0.5f, luma(grey), 1e-3f)
        assertTrue(grey[0] - grey[1] > 0.3f)
        val shade = run(red, 1f, 0.2f, 0.2f, 0.2f)
        assertTrue(shade[0] > shade[1] && luma(shade) < 0.21f)
        for (x in listOf(0f, 1f)) assertTrue(run(red, 1f, x, x, x).all { abs(it - x) < 1e-3f })
        assertEquals(listOf(0.5f, 0.5f, 0.5f), run(red, 0f, 0.5f, 0.5f, 0.5f).toList())
    }

    @Test
    fun `doi sac mau giu xam va do sang, ria vung khong ra cau vong`() {
        val m = base.copy(hue = 120f)
        assertTrue(run(m, 1f, 0.4f, 0.4f, 0.4f).all { abs(it - 0.4f) < 1e-3f })
        val c = run(m, 1f, 0.7f, 0.3f, 0.3f)
        assertTrue(c[1] > c[0] && c[1] > c[2], c.toList().toString())
        val half = run(m, 0.5f, 0.7f, 0.3f, 0.3f)
        for (i in 0..2) assertEquals((c[i] + floatArrayOf(0.7f, 0.3f, 0.3f)[i]) / 2f, half[i], 1e-4f)
        val pink = run(base.copy(tint = 100f), 1f, 0.5f, 0.5f, 0.5f)
        assertTrue(pink[1] < 0.46f && pink[0] > 0.5f && pink[2] > 0.5f)
    }

    @Test
    fun `chi chinh mau cung lam doi anh va khoa anh`() {
        val m = base.copy(color = 60f, colorHue = 210f)
        assertTrue(m.active)
        val p = EditParams(null, emptyMap(), locals = listOf(m))
        val out = EffectMath.apply(IntArray(100) { 0xFF808080.toInt() }, 10, 10, 0, 0, 10, 10, EffectSettings.from(p), null)
        assertTrue((out[5] and 0xFF) > ((out[5] shr 16) and 0xFF) + 30)
        fun key(vararg l: LocalMask) = com.tetherlut.edit.render.RenderKey.of(EditParams(null, emptyMap(), locals = l.toList()), null)
        assertTrue(key(m) != key())
        assertTrue(key(m) != key(m.copy(colorHue = 211f)))
        assertEquals(key(m), key(m.copy(fromCombo = true)))
        assertEquals(key(), key(base)) // vùng chưa chỉnh gì thì ảnh không đổi
    }

    @Test
    fun `so hong trong tep khong lot vao phep tinh`() {
        val bad = LocalMask(LocalKind.RECT, Float.NaN, 9f, Float.NaN, -4f, Float.NaN, angle = 999f, hue = Float.NaN, color = 1e9f)
        val c = bad.clamped()
        assertTrue(listOf(c.ax, c.ay, c.bx, c.by, c.feather, c.angle, c.hue, c.color).all { it.isFinite() })
        assertEquals(100f, c.color)
    }
}
