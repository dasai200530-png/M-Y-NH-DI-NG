package com.tetherlut.app.ui.editor

import com.tetherlut.app.beauty.AnalysisStatus
import com.tetherlut.app.render.ViewportMath
import com.tetherlut.edit.RestoreDot
import com.tetherlut.edit.beauty.BodyData
import com.tetherlut.edit.beauty.CategoryMask
import com.tetherlut.edit.beauty.PhotoAnalysis
import com.tetherlut.edit.beauty.PoseMesh
import com.tetherlut.edit.session.SessionOps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrushFixTest {
    private val dot = RestoreDot(0.5f, 0.5f, 0.01f)

    @Test
    fun pushHasRoomUntil64() {
        assertNull(BrushLogic.pushFullMessage(0))
        assertNull(BrushLogic.pushFullMessage(SessionOps.MAX_PUSHES - 1))
        assertEquals("Đã dùng hết 64 nét cọ đẩy – hãy hoàn tác bớt", BrushLogic.pushFullMessage(SessionOps.MAX_PUSHES))
    }

    @Test
    fun restorePlanReportsNoRoomAndTruncation() {
        val full = BrushLogic.restorePlan(SessionOps.MAX_RESTORES, listOf(dot))
        assertTrue(full.first.isEmpty())
        assertEquals("Đã đủ 256 chấm khôi phục – hãy hoàn tác bớt", full.second)
        val cut = BrushLogic.restorePlan(SessionOps.MAX_RESTORES - 2, List(5) { dot })
        assertEquals(2, cut.first.size)
        assertEquals("Đã đủ 256 chấm khôi phục – hãy hoàn tác bớt", cut.second)
        val fits = BrushLogic.restorePlan(10, List(5) { dot })
        assertEquals(5, fits.first.size)
        assertNull(fits.second)
        // Vừa đủ chỗ: không cắt, không báo.
        assertNull(BrushLogic.restorePlan(SessionOps.MAX_RESTORES - 5, List(5) { dot }).second)
    }

    private fun analysis(version: Int, bodies: List<BodyData>) =
        PhotoAnalysis(version = version, imageW = 100, imageH = 100, faces = emptyList(), maskW = 4, maskH = 4, bodies = bodies) to
            CategoryMask(4, 4, ByteArray(16))

    private fun body(shoulderHalf: Float): BodyData {
        val lm = FloatArray(PoseMesh.COUNT * 3)
        fun set(i: Int, x: Float, y: Float) {
            lm[3 * i] = x; lm[3 * i + 1] = y; lm[3 * i + 2] = 1f
        }
        set(PoseMesh.L_SHOULDER, 0.5f - shoulderHalf, 0.3f)
        set(PoseMesh.R_SHOULDER, 0.5f + shoulderHalf, 0.3f)
        set(PoseMesh.L_HIP, 0.45f, 0.6f)
        set(PoseMesh.R_HIP, 0.55f, 0.6f)
        return BodyData(lm)
    }

    @Test
    fun bodyNoteMapsStatusToText() {
        val v1 = analysis(1, emptyList())
        val v2none = analysis(PhotoAnalysis.CURRENT_VERSION, emptyList())
        val v2front = analysis(PhotoAnalysis.CURRENT_VERSION, listOf(body(0.2f)))
        val v2side = analysis(PhotoAnalysis.CURRENT_VERSION, listOf(body(0.01f)))
        fun note(s: FaceScan?, sel: Int? = null) = BeautyLogic.bodyNote(s, sel)
        assertEquals(BodyNote.NONE, note(null))
        assertEquals(BodyNote.FAILED_SCAN, note(FaceScan("p", AnalysisStatus.FAILED)))
        assertEquals(BodyNote.DETECTING, note(FaceScan("p", AnalysisStatus.RUNNING)))
        assertEquals(BodyNote.DETECTING, note(FaceScan("p", AnalysisStatus.DONE, v1, bodiesPending = true)))
        // v1 và không còn đang lấy dáng (lỗi / chưa yêu cầu) → không còn "đang nhận diện".
        assertEquals(BodyNote.FAILED_BODIES, note(FaceScan("p", AnalysisStatus.DONE, v1)))
        assertEquals(BodyNote.NO_BODIES, note(FaceScan("p", AnalysisStatus.DONE, v2none)))
        assertEquals(BodyNote.NONE, note(FaceScan("p", AnalysisStatus.DONE, v2front), 0))
        assertEquals(BodyNote.SIDE, note(FaceScan("p", AnalysisStatus.DONE, v2side), 0))
        assertEquals(BodyNote.SIDE, note(FaceScan("p", AnalysisStatus.DONE, v2side), null))
        // Thanh người chỉ mở khi có người hoặc đang nhận diện.
        assertTrue(BeautyLogic.bodySlidersEnabled(BodyNote.NONE))
        assertTrue(BeautyLogic.bodySlidersEnabled(BodyNote.SIDE))
        assertTrue(BeautyLogic.bodySlidersEnabled(BodyNote.DETECTING))
        assertTrue(!BeautyLogic.bodySlidersEnabled(BodyNote.FAILED_BODIES))
        assertTrue(!BeautyLogic.bodySlidersEnabled(BodyNote.NO_BODIES))
        assertTrue(!BeautyLogic.bodySlidersEnabled(BodyNote.FAILED_SCAN))
    }

    @Test
    fun viewportRectIsSharedByTransformAndRenderer() {
        val cases = listOf(
            floatArrayOf(1f, 0f, 0f), floatArrayOf(3f, -200f, 40f), floatArrayOf(8f, 900f, -700f),
        )
        for (c in cases) {
            val t = ViewTransform(1080, 1920, 4000, 3000, c[0], c[1], c[2])
            val r = ViewportMath.imageRect(1080, 1920, 4000, 3000, c[0], c[1], c[2])
            val tl = t.toScreen(0f, 0f)
            val br = t.toScreen(4000f, 3000f)
            assertEquals(r[0], tl.x, 1e-2f)
            assertEquals(r[1], tl.y, 1e-2f)
            assertEquals(r[2], br.x, 1e-2f)
            assertEquals(r[3], br.y, 1e-2f)
            val ndc = ViewportMath.ndcRect(r, 1080, 1920)
            assertEquals(2f * r[0] / 1080 - 1f, ndc[0], 1e-4f)
            assertEquals(1f - 2f * r[1] / 1920, ndc[1], 1e-4f)
            assertEquals(2f * r[2] / 1080 - 1f, ndc[2], 1e-4f)
            assertEquals(1f - 2f * r[3] / 1920, ndc[3], 1e-4f)
        }
        // Chưa phóng = đúng công thức vừa khít cũ của renderer: (-sx, sy, sx, -sy).
        val n = ViewportMath.ndcRect(ViewportMath.imageRect(1000, 1000, 2000, 1000, 1f, 0f, 0f), 1000, 1000)
        assertEquals(-1f, n[0], 1e-5f)
        assertEquals(0.5f, n[1], 1e-5f)
        assertEquals(1f, n[2], 1e-5f)
        assertEquals(-0.5f, n[3], 1e-5f)
    }
}
