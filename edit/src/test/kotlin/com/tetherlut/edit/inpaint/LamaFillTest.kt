package com.tetherlut.edit.inpaint

import java.util.Random
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class LamaFillTest {
    private val n = LamaFill.SIDE * LamaFill.SIDE
    private fun gray(v: Int) = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
    private fun rect(w: Int, h: Int, l: Int, t: Int, r: Int, b: Int) =
        ByteArray(w * h) { if (it % w in l until r && it / w in t until b) -1 else 0 }

    @Test fun `mat na rong tra nguyen anh va khong goi mang`() {
        val src = IntArray(100 * 80) { gray(it % 200) }
        val out = LamaFill.fill(src, 100, 80, ByteArray(src.size), { _, _ -> error("không được gọi") })
        assertContentEquals(src, out)
    }

    @Test fun `dau vao mang dung khuon va diem ngoai vung giu nguyen`() {
        val w = 300
        val h = 200
        val src = IntArray(w * h) { (0xFF shl 24) or (200 shl 16) or (100 shl 8) or (it % 50) }
        val mask = rect(w, h, 100, 60, 160, 120)
        val out = LamaFill.fill(src, w, h, mask, { im, m ->
            assertEquals(3 * n, im.size)
            assertEquals(n, m.size)
            val inside = 80 * LamaFill.SIDE + 120
            assertEquals(1f, m[inside])
            assertEquals(0f, im[inside], "vật cần xóa không được lọt vào mạng")
            assertEquals(200 / 255f, im[0], 1e-4f)
            assertEquals(100 / 255f, im[n], 1e-4f)
            // Phần đệm lặp gương: cột 300 giống cột 299, cột 479 = cột 120 (đang che).
            assertEquals(im[2 * n + 299], im[2 * n + 300])
            assertEquals(1f, m[80 * LamaFill.SIDE + 479])
            FloatArray(3 * n) { if (it < n) 10f else if (it < 2 * n) 20f else 300f }
        })
        for (i in src.indices) if (mask[i].toInt() == 0) assertEquals(src[i], out[i])
        assertEquals((0xFF shl 24) or (10 shl 16) or (20 shl 8) or 255, out[80 * w + 120])
    }

    @Test fun `vung lon van con van min nhu nen`() {
        val w = 1400
        val h = 1100
        val rnd = Random(4)
        val src = IntArray(w * h) { gray(128 + rnd.nextInt(81) - 40) }
        val mask = rect(w, h, 450, 300, 950, 800)
        // Mạng lý tưởng nhưng trơn: chỉ trả màu trung bình.
        val out = LamaFill.fill(src, w, h, mask, { _, _ -> FloatArray(3 * n) { 128f } })
        fun roughness(a: IntArray, l: Int, t: Int, r: Int, b: Int): Double {
            var s = 0.0
            for (y in t until b) for (x in l until r) s += abs((a[y * w + x] and 255) - (a[y * w + x + 1] and 255))
            return s / ((r - l) * (b - t))
        }
        val want = roughness(src, 20, 20, 400, 280)
        val got = roughness(out, 470, 320, 930, 780)
        println("MEASURE_LAMA_DETAIL nền $want vá $got")
        assertTrue(got > 0.8 * want, "vân $got so với nền $want")
        val mean = (320 until 780).sumOf { y -> (470 until 930).sumOf { x -> out[y * w + x] and 255 } } / (460.0 * 460)
        assertEquals(128.0, mean, 3.0)
    }

    @Test fun `ket qua mang hong thi nem loi`() {
        val src = IntArray(64 * 64) { gray(90) }
        val mask = rect(64, 64, 20, 20, 40, 40)
        assertFailsWith<IllegalStateException> { LamaFill.fill(src, 64, 64, mask, { _, _ -> FloatArray(5) }) }
        assertFailsWith<IllegalStateException> { LamaFill.fill(src, 64, 64, mask, { _, _ -> FloatArray(3 * n) { Float.NaN } }) }
    }

    @Test fun `huy duoc sau khi mang chay`() {
        val src = IntArray(600 * 600) { gray(90) }
        var ran = false
        assertFailsWith<CancellationException> {
            LamaFill.fill(src, 600, 600, rect(600, 600, 200, 200, 400, 400), { _, _ -> ran = true; FloatArray(3 * n) }, isCancelled = { ran })
        }
    }

    @Test fun `che kin ca anh van khong sap`() {
        val src = IntArray(700 * 700) { gray(90) }
        val out = LamaFill.fill(src, 700, 700, ByteArray(src.size) { -1 }, { _, _ -> FloatArray(3 * n) { 55f } })
        assertEquals(gray(55), out[350 * 700 + 350])
    }
}
