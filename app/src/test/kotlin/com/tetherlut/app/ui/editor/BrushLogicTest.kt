package com.tetherlut.app.ui.editor

import com.tetherlut.edit.beauty.BeautyMath
import com.tetherlut.edit.beauty.BeautyPlan
import com.tetherlut.edit.beauty.LegRemap
import com.tetherlut.edit.beauty.Vec2
import com.tetherlut.edit.session.SessionOps
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrushLogicTest {
    private val eps = 1e-4f

    // --- Cọ đẩy ---

    @Test
    fun pushStrokeIsNormalizedByWidthHeightAndLongEdge() {
        // Ảnh 1000x500 (cạnh dài 1000): tâm (100,100) -> (0.1, 0.2); r = 100px -> 0.1; V = (40,30)px, |V| = 50 <= 80.
        val s = BrushLogic.pushStroke(Vec2(100f, 100f), Vec2(140f, 130f), 100f, 1000, 500)!!
        assertEquals(0.1f, s.cx, eps)
        assertEquals(0.2f, s.cy, eps)
        assertEquals(0.1f, s.r, eps)
        assertEquals(0.04f, s.vx, eps)
        assertEquals(0.03f, s.vy, eps)
    }

    // --- I2: toạ độ cọ theo ảnh đã kéo chân (p -> p1 = legInverse(p)) ---

    private val legs = LegRemap(0.5f, 0.8f, 1.1f)

    @Test
    fun toP1UsesBeautyMathLegInverse() {
        assertEquals(Vec2(30f, 20f), BrushLogic.toP1(Vec2(30f, 20f), null, 100))
        for (y in floatArrayOf(10f, 49f, 60f, 82f, 95f)) {
            val p = BrushLogic.toP1(Vec2(7f, y), legs, 100)
            assertEquals(7f, p.x, eps)
            assertEquals(BeautyMath.legInverse(y, legs, 100), p.y, eps)
        }
        assertEquals(10f, BrushLogic.toP1(Vec2(1f, 10f), legs, 100).y, eps)   // above y0 unchanged
    }

    @Test
    fun pushStrokeMapsStartAndEndSeparatelyThroughLegs() {
        // 100x100 image: start (40, 60), end (40, 72). Both below y0 = 50 inside the stretched span.
        val s0 = BeautyMath.legInverse(60f, legs, 100)
        val e0 = BeautyMath.legInverse(72f, legs, 100)
        val s = BrushLogic.pushStroke(Vec2(40f, 60f), Vec2(40f, 72f), 50f, 100, 100, legs)!!
        assertEquals(40f / 100f, s.cx, eps)
        assertEquals(s0 / 100f, s.cy, eps)
        assertEquals(0f, s.vx, eps)
        assertEquals((e0 - s0) / 100f, s.vy, eps)
        assertTrue(e0 - s0 < 12f)   // stretch compresses the source distance
        // Without legs: unchanged behaviour.
        val plain = BrushLogic.pushStroke(Vec2(40f, 60f), Vec2(40f, 72f), 50f, 100, 100)!!
        assertEquals(0.12f, plain.vy, eps)
    }

    @Test
    fun restoreDotsAreMappedIndividuallyThroughLegs() {
        val path = listOf(Vec2(20f, 55f), Vec2(20f, 90f))
        val plain = BrushLogic.restoreDots(path, 20f, 100, 100)
        val mapped = BrushLogic.restoreDots(path, 20f, 100, 100, legs = legs)
        assertEquals(plain.size, mapped.size)
        for (i in plain.indices) {
            assertEquals(plain[i].cx, mapped[i].cx, eps)
            assertEquals(BeautyMath.legInverse(plain[i].cy * 100f, legs, 100) / 100f, mapped[i].cy, eps)
        }
    }

    @Test
    fun eraseModeShowsThePreviewWithoutTheBeautyPlan() {
        val plan = BeautyPlan(emptyList(), null, 0f, 0f, FloatArray(0), FloatArray(0), 0.1f, legs = legs)
        assertEquals(null, BrushLogic.previewBeauty(plan, BrushTool.ERASE))
        assertEquals(null, BrushLogic.previewBeauty(plan, BrushTool.HEAL))
        assertEquals(plan, BrushLogic.previewBeauty(plan, BrushTool.PUSH))
        assertEquals(plan, BrushLogic.previewBeauty(plan, BrushTool.RESTORE))
        assertEquals(plan, BrushLogic.previewBeauty(plan, null))
    }

    @Test
    fun pushStrokeClampsDisplacementToHalfR() {
        val s = BrushLogic.pushStroke(Vec2(100f, 100f), Vec2(100f + 300f, 100f + 400f), 100f, 1000, 500)!!
        assertEquals(0.05f, hypot(s.vx, s.vy), eps)
        // Hướng giữ nguyên (3:4).
        assertEquals(0.03f, s.vx, eps)
        assertEquals(0.04f, s.vy, eps)
    }

    @Test
    fun pushStrokeWithoutMovementOrBadInputIsNull() {
        assertNull(BrushLogic.pushStroke(Vec2(5f, 5f), Vec2(5f, 5f), 50f, 100, 100))
        assertNull(BrushLogic.pushStroke(Vec2(5f, 5f), Vec2(9f, 5f), 0f, 100, 100))
        assertNull(BrushLogic.pushStroke(Vec2(5f, 5f), Vec2(Float.NaN, 5f), 10f, 100, 100))
        assertNull(BrushLogic.pushStroke(Vec2(5f, 5f), Vec2(9f, 5f), 10f, 0, 100))
    }

    // --- Cọ khôi phục ---

    @Test
    fun restoreDotsAreSpacedHalfRadiusAlongTheDrag() {
        // r = 20px -> cách 10px: x = 0,10,...,100 -> 11 chấm.
        val dots = BrushLogic.restoreDots(listOf(Vec2(0f, 0f), Vec2(100f, 0f)), 20f, 1000, 1000)
        assertEquals(11, dots.size)
        dots.forEachIndexed { i, d ->
            assertEquals(i * 10f / 1000f, d.cx, eps)
            assertEquals(0f, d.cy, eps)
            assertEquals(0.02f, d.r, eps)
        }
    }

    @Test
    fun restoreDotsFollowACornerByArcLength() {
        // Đi 30px sang phải rồi 30px xuống, r = 20 (cách 10): chấm ở 0,10,20,30 rồi (30,10),(30,20),(30,30).
        val dots = BrushLogic.restoreDots(listOf(Vec2(0f, 0f), Vec2(30f, 0f), Vec2(30f, 30f)), 20f, 100, 100)
        assertEquals(7, dots.size)
        assertEquals(0.3f, dots[3].cx, eps)
        assertEquals(0f, dots[3].cy, eps)
        assertEquals(0.3f, dots[6].cx, eps)
        assertEquals(0.3f, dots[6].cy, eps)
    }

    @Test
    fun singleTapMakesOneDot() {
        val dots = BrushLogic.restoreDots(listOf(Vec2(50f, 40f)), 10f, 100, 200)
        assertEquals(1, dots.size)
        assertEquals(0.5f, dots[0].cx, eps)
        assertEquals(0.2f, dots[0].cy, eps)
        assertEquals(0.05f, dots[0].r, eps) // r theo cạnh dài 200
    }

    @Test
    fun restoreDotsAreCutAt256AndAtTheRoomLeft() {
        val path = listOf(Vec2(0f, 0f), Vec2(5000f, 0f))
        assertEquals(SessionOps.MAX_RESTORES, BrushLogic.restoreDots(path, 4f, 6000, 1000).size)
        assertEquals(6, BrushLogic.restoreDots(path, 4f, 6000, 1000, room = 6).size)
        assertTrue(BrushLogic.restoreDots(path, 4f, 6000, 1000, room = 0).isEmpty())
    }

    // --- Màn hình <-> ảnh ---

    private fun transform(zoom: Float = 1f, panX: Float = 0f, panY: Float = 0f) =
        ViewTransform(1000, 1000, 2000, 1000, zoom, panX, panY)

    @Test
    fun fitMapsImageCornersWithLetterbox() {
        val t = transform()
        assertEquals(0.5f, t.scale, eps)
        val tl = t.toScreen(0f, 0f)
        assertEquals(0f, tl.x, eps)
        assertEquals(250f, tl.y, eps)
        val back = t.toImage(1000f, 750f)
        assertEquals(2000f, back.x, eps)
        assertEquals(1000f, back.y, eps)
    }

    @Test
    fun zoomAndPanRoundTrip() {
        val t = transform(zoom = 3f, panX = -200f, panY = 40f)
        for ((x, y) in listOf(100f to 50f, 1900f to 900f, 1000f to 500f)) {
            val s = t.toScreen(x, y)
            val i = t.toImage(s.x, s.y)
            assertEquals(x, i.x, 1e-2f)
            assertEquals(y, i.y, 1e-2f)
        }
    }

    @Test
    fun pinchKeepsTheImagePointUnderTheFingers() {
        val t = transform(zoom = 2f, panX = 100f, panY = 0f)
        val focus = Vec2(800f, 500f)
        val before = t.toImage(focus.x, focus.y)
        val z = t.withGesture(focus, focus, 2f)
        assertEquals(4f, z.zoom, eps)
        val after = z.toImage(focus.x, focus.y)
        assertEquals(before.x, after.x, 1e-2f)
        assertEquals(before.y, after.y, 1e-2f)
    }

    @Test
    fun twoFingerPanMovesTheImageWithTheFingers() {
        val t = transform(zoom = 2f)
        val p = t.toImage(500f, 500f)
        val moved = t.withGesture(Vec2(500f, 500f), Vec2(400f, 500f), 1f)
        val s = moved.toScreen(p.x, p.y)
        assertEquals(400f, s.x, 1e-2f)
        assertEquals(500f, s.y, 1e-2f)
    }

    @Test
    fun zoomIsClampedTo1And8() {
        val t = transform()
        assertEquals(8f, t.withGesture(Vec2(500f, 500f), Vec2(500f, 500f), 100f).zoom, eps)
        val z = transform(zoom = 2f).withGesture(Vec2(500f, 500f), Vec2(500f, 500f), 0.01f)
        assertEquals(1f, z.zoom, eps)
        assertEquals(0f, z.panX, eps)
        assertEquals(0f, z.panY, eps)
    }

    @Test
    fun panKeepsTheImageCoveringTheView() {
        // Zoom 2: ảnh hiển thị 2000x1000 trong khung 1000x1000 -> tối đa dời ngang 500, dọc 0 (vừa chiều cao).
        val far = transform(zoom = 2f).withGesture(Vec2(0f, 0f), Vec2(5000f, 5000f), 1f)
        assertEquals(500f, far.panX, eps)
        assertEquals(0f, far.panY, eps)
        val farBack = transform(zoom = 2f).withGesture(Vec2(5000f, 5000f), Vec2(0f, 0f), 1f)
        assertEquals(-500f, farBack.panX, eps)
        // Zoom 1: chiều cao ảnh nhỏ hơn khung -> luôn canh giữa; chiều rộng vừa khít -> không dời.
        val z1 = transform().withGesture(Vec2(0f, 0f), Vec2(300f, 300f), 1f)
        assertEquals(0f, z1.panX, eps)
        assertEquals(0f, z1.panY, eps)
        // Zoom 4: dọc được dời tới (4*1000*0.5... ) = (2000*... ) ảnh cao 2000 > 1000 -> tối đa 500.
        val z4 = transform(zoom = 4f).withGesture(Vec2(0f, 0f), Vec2(0f, 9999f), 1f)
        assertEquals(500f, z4.panY, eps)
    }

    // --- Mặt nạ vùng xóa ---

    @Test
    fun maskBoundsOfASingleDisc() {
        // Điểm (10,10) r=3 trên lưới 32x32: tâm ô nằm trong đĩa là 7.5..12.5 -> ô 7..12 -> khung [7,13).
        val m = BrushLogic.rasterize(listOf(MaskStroke(3f, listOf(Vec2(10f, 10f)))), 32, 32)
        assertEquals(PixelBounds(7, 7, 13, 13), BrushLogic.bounds(m))
        assertTrue(m.data[10 * 32 + 10].toInt() != 0)
        assertEquals(0, m.data[0].toInt())
    }

    @Test
    fun maskBoundsOfASegmentAndClippedAtTheEdges() {
        val seg = BrushLogic.rasterize(listOf(MaskStroke(2f, listOf(Vec2(5f, 5f), Vec2(25f, 5f)))), 32, 32)
        assertEquals(PixelBounds(3, 3, 27, 7), BrushLogic.bounds(seg))
        assertTrue(seg.data[5 * 32 + 15].toInt() != 0)
        val edge = BrushLogic.rasterize(listOf(MaskStroke(6f, listOf(Vec2(1f, 1f)))), 32, 32)
        val b = BrushLogic.bounds(edge)!!
        assertEquals(0, b.left)
        assertEquals(0, b.top)
        assertEquals(7, b.right)
    }

    @Test
    fun maskUnionsStrokesAndEmptyHasNoBounds() {
        val none = BrushLogic.rasterize(emptyList(), 16, 16)
        assertNull(BrushLogic.bounds(none))
        val outside = BrushLogic.rasterize(listOf(MaskStroke(2f, listOf(Vec2(-50f, -50f)))), 16, 16)
        assertNull(BrushLogic.bounds(outside))
        val two = BrushLogic.rasterize(
            listOf(MaskStroke(1.5f, listOf(Vec2(3f, 3f))), MaskStroke(1.5f, listOf(Vec2(12f, 12f)))), 16, 16,
        )
        val b = BrushLogic.bounds(two)!!
        assertTrue(b.left <= 2 && b.top <= 2 && b.right >= 13 && b.bottom >= 13)
        assertEquals(16, two.w)
        assertEquals(16, two.h)
    }

    @Test
    fun brushRadiusGrowsWithTheSliderAndStaysInRange() {
        val small = BrushLogic.radiusScreenPx(0f, 2f)
        val big = BrushLogic.radiusScreenPx(1f, 2f)
        assertTrue(small > 0f && big > small)
        assertEquals(small, BrushLogic.radiusScreenPx(-3f, 2f), eps)
        assertEquals(big, BrushLogic.radiusScreenPx(7f, 2f), eps)
    }
}
