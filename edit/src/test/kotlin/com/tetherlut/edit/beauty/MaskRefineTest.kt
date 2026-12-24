package com.tetherlut.edit.beauty

import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MaskRefineTest {
    private val w = 400
    private val h = 300

    private fun rgb(r: Int, g: Int, b: Int) =
        (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    /** Mép thật của người ở hàng [y]: lượn sóng quanh x = 200. */
    private fun edge(y: Int) = 200 + 9 * sin(y / 11.0)

    /** Người (áo xanh, độ sáng gần bằng nền nâu, nên phải nhìn màu mới tách được) bên trái mép. */
    private fun image(): IntArray {
        val rnd = Random(4)
        return IntArray(w * h) {
            val k = rnd.nextInt(-7, 8)
            if (it % w < edge(it / w)) rgb(70 + k, 110 + k, 165 + k) else rgb(140 + k, 105 + k, 70 + k)
        }
    }

    private fun wrong(m: CategoryMask): Int =
        (0 until w * h).count { (m.data[it].toInt() != 0) != (it % w < edge(it / w)) }

    @Test
    fun coarseEdgeFollowsTheRealEdge() {
        // Mặt nạ thô: khối 8 px như model 256, lệch thêm 4 px.
        val coarse = CategoryMask(w, h, ByteArray(w * h) {
            val bx = (it % w) / 8 * 8
            val by = (it / w) / 8 * 8 + 4
            if (bx < edge(by) + 4) 4 else 0
        })
        val out = MaskRefine.refine(coarse, image(), w, h)
        assertEquals(w, out.w)
        assertEquals(h, out.h)
        assertTrue(wrong(out) <= wrong(coarse) / 3, "điểm sai: ${wrong(coarse)} -> ${wrong(out)}")
    }

    /** Nền rối nhiều màu, áo kẻ sọc nhiều màu, có mảng nền trùng màu áo: sửa viền không được làm mặt nạ tệ đi. */
    @Test
    fun clutteredSceneNeverGetsWorse() {
        for (seed in 1..6) {
            val rnd = Random(seed)
            fun palette() = List(5) { rgb(rnd.nextInt(30, 230), rnd.nextInt(30, 230), rnd.nextInt(30, 230)) }
            val shirt = palette()
            val wall = palette() + shirt[0]
            val img = IntArray(w * h) {
                val x = it % w
                val y = it / w
                val c = if (x < edge(y)) shirt[(y / 14) % 5] else wall[(x / 23 + 3 * (y / 31)) % 6]
                val k = rnd.nextInt(-9, 10)
                rgb((c shr 16 and 255) + k, (c shr 8 and 255) + k, (c and 255) + k)
            }
            val shift = rnd.nextInt(-5, 6)
            val coarse = CategoryMask(w, h, ByteArray(w * h) { if ((it % w) / 8 * 8 < edge(it / w / 8 * 8 + 4) + shift) 4 else 0 })
            val out = MaskRefine.refine(coarse, img, w, h)
            assertTrue(wrong(out) <= wrong(coarse), "cảnh $seed: điểm sai ${wrong(coarse)} -> ${wrong(out)}")
        }
    }

    /** Cánh tay mảnh 10 px đưa ra nền khác màu phải còn nguyên. */
    @Test
    fun thinArmSurvives() {
        fun arm(x: Int, y: Int) = x < 120 || (x < 300 && y in 140 until 150)
        val rnd = Random(2)
        val img = IntArray(w * h) { val k = rnd.nextInt(-7, 8); if (arm(it % w, it / w)) rgb(205 + k, 160 + k, 135 + k) else rgb(90 + k, 120 + k, 95 + k) }
        val cat = CategoryMask(w, h, ByteArray(w * h) { if (arm(it % w, it / w)) 2 else 0 })
        val out = MaskRefine.refine(cat, img, w, h)
        val lost = (0 until w * h).count { arm(it % w, it / w) && out.data[it].toInt() == 0 }
        assertTrue(lost <= 40, "mất $lost điểm")
    }

    @Test
    fun farFromTheEdgeClassesAreKept() {
        val cat = CategoryMask(w, h, ByteArray(w * h) {
            val x = it % w
            when {
                x >= 200 -> 0
                it / w < 100 -> 1
                it / w < 200 -> 3
                else -> 4
            }.toByte()
        })
        val out = MaskRefine.refine(cat, image(), w, h)
        for (y in 0 until h) for (x in 0 until w) {
            if (abs(x - 200) > MaskRefine.BAND + 1) assertEquals(cat.data[y * w + x], out.data[y * w + x], "($x,$y)")
        }
    }

    @Test
    fun flatImageLeavesTheMaskAlone() {
        val cat = CategoryMask(w, h, ByteArray(w * h) { if (it % w < 200) 4 else 0 })
        val out = MaskRefine.refine(cat, IntArray(w * h) { rgb(120, 120, 120) }, w, h)
        assertContentEquals(cat.data, out.data)
    }

    @Test
    fun emptyAndFullMasksPassThrough() {
        for (cls in byteArrayOf(0, 3)) {
            val cat = CategoryMask(w, h, ByteArray(w * h) { cls })
            assertContentEquals(cat.data, MaskRefine.refine(cat, image(), w, h).data)
        }
    }

    @Test
    fun largeImageIsWorkedAtBoundedSizeAndSmallMaskIsUpsampled() {
        val iw = 2400
        val ih = 1200
        val out = MaskRefine.refine(
            CategoryMask(64, 32, ByteArray(64 * 32) { if (it % 64 < 32) 2 else 0 }),
            IntArray(iw * ih) { if (it % iw < iw / 2) rgb(200, 160, 140) else rgb(30, 60, 40) }, iw, ih,
        )
        assertEquals(MaskRefine.MAX_EDGE, out.w)
        assertEquals(MaskRefine.MAX_EDGE / 2, out.h)
        assertEquals(2, out.data[100 * out.w + 10].toInt())
        assertEquals(0, out.data[100 * out.w + out.w - 10].toInt())
    }
}
