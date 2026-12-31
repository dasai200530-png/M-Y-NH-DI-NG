package com.tetherlut.edit.beauty

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Khung giả 180 × 320: mặt trái xoan màu da, tóc đen phía trên, một cánh tay chữ nhật, nền xanh. */
class SkinTrackerTest {
    private val w = 180
    private val h = 320
    private val skin = 0xFFC89678.toInt()
    private val wall = 0xFF4A6E8C.toInt()
    private val hair = 0xFF14100E.toInt()

    /** Mặt mẫu có thêm viền mắt hình bầu dục (bản gốc chỉ đặt hai khóe mắt). */
    private fun face(cx: Float = 0.5f): FaceData {
        val a = SyntheticFace.frontal(cx, 0.35f, 0.7f).landmarks.copyOf()
        for ((ids, x) in listOf(FaceMesh.RIGHT_EYE to -0.06f, FaceMesh.LEFT_EYE to 0.06f)) ids.forEachIndexed { n, i ->
            val t = 2 * PI * n / ids.size
            a[2 * i] = cx + x + 0.03f * cos(t).toFloat()
            a[2 * i + 1] = 0.31f + 0.008f * sin(t).toFloat()
        }
        return FaceData(a)
    }

    private fun inFace(x: Int, y: Int, cx: Float): Boolean {
        val dx = ((x + 0.5f) / w - cx) / 0.14f
        val dy = ((y + 0.5f) / h - 0.35f) / 0.189f
        return dx * dx + dy * dy < 1f
    }

    private fun inArm(x: Int, y: Int, armX: Int) = x in armX until armX + 30 && y in 220 until 300

    private fun frame(cx: Float = 0.5f, armX: Int = 20, noise: Int = 0, seed: Int = 1): IntArray {
        val r = Random(seed)
        return IntArray(w * h) {
            val x = it % w
            val y = it / w
            val c = when {
                inFace(x, y, cx) -> if (y < h * 0.22f) hair else skin
                inArm(x, y, armX) -> skin
                else -> wall
            }
            if (noise == 0) return@IntArray c
            fun ch(s: Int) = ((c shr s and 255) + r.nextInt(-noise, noise + 1)).coerceIn(0, 255) shl s
            (255 shl 24) or ch(16) or ch(8) or ch(0)
        }
    }

    /** Bộ tách giả: thô, lưới 64 × 64. */
    private fun prob(cx: Float = 0.5f, armX: Int = 20) = SkinProb(64, 64, FloatArray(64 * 64) {
        val x = (it % 64 * w + w / 2) / 64
        val y = (it / 64 * h + h / 2) / 64
        if (inFace(x, y, cx) || inArm(x, y, armX)) 1f else 0f
    })

    private fun LiveSkin.at(x: Int, y: Int) = masks.skin[y * w + x].toInt() and 255

    private fun started(): SkinTracker = SkinTracker().also {
        val f = frame()
        assertTrue(it.isCut(f, w, h))
        it.faces(listOf(face()), w, h)
        it.skin(prob(), f, w, h)
        it.masks(f, w, h)
    }

    @Test
    fun `chi da nam trong mat na, khong co nen, toc va mat`() {
        val f = frame()
        val m = started().masks(f, w, h)
        assertTrue(m.at(90, 130) > 240, "má")
        assertTrue(m.at(35, 260) > 240, "tay")
        assertEquals(0, m.at(90, 62), "tóc nằm trong khung mặt nhưng không giống màu da")
        assertEquals(0, m.at(150, 40), "nền")
        assertEquals(0, m.at(54, 260), "nền cách tay 4 điểm")
        val eyes = m.masks.eyes.indices.filter { m.masks.eyes[it].toInt() != 0 }
        assertTrue(eyes.isNotEmpty())
        assertEquals(0, m.at((w * 0.44f).toInt(), (h * 0.31f).toInt()), "mắt không bị làm mịn")
        assertEquals(0.015f * 0.4f * 0.7f * w / h, m.radiusNorm, 1e-4f)
    }

    @Test
    fun `tay di chuyen thi vien theo ngay du bo tach chua chay lai`() {
        val t = started()
        var m = t.masks(frame(armX = 20), w, h)
        for (k in 1..3) m = t.masks(frame(armX = 20 + k * 2), w, h)
        assertTrue(m.at(28, 260) > 200, "tay ở chỗ mới")
        assertTrue(m.at(21, 260) < 90, "chỗ tay vừa rời: ${m.at(21, 260)}")
    }

    @Test
    fun `hinh dung yen co nhieu thi mat na khong nhap nhay`() {
        val t = started()
        var last = t.masks(frame(noise = 8, seed = 100), w, h).masks.skin
        var worst = 0.0
        for (k in 1..12) {
            // Điểm mặt cũng rung nhẹ như mô hình thật.
            t.faces(listOf(face(0.5f + if (k % 2 == 0) 0.001f else -0.001f)), w, h)
            if (k % 4 == 0) t.skin(prob(), frame(), w, h)
            val now = t.masks(frame(noise = 8, seed = 100 + k), w, h).masks.skin
            worst = maxOf(worst, now.indices.sumOf { abs((now[it].toInt() and 255) - (last[it].toInt() and 255)) } / 255.0 / now.size)
            last = now
        }
        assertTrue(worst < 0.004, "đổi $worst mỗi khung")
    }

    @Test
    fun `mat mat dau thi mo dan, thay lai thi hien dan`() {
        val t = started()
        val f = frame()
        fun eyes() = t.masks(f, w, h).masks.eyes.maxOf { it.toInt() and 255 }
        val full = eyes()
        t.faces(emptyList(), w, h)
        assertTrue(t.lost)
        val next = eyes()
        assertTrue(next in 1 until full, "$next / $full")
        repeat(8) { t.faces(emptyList(), w, h) }
        assertEquals(0, t.faceCount)
        assertEquals(0, eyes())
        t.faces(listOf(face()), w, h)
        assertTrue(eyes() <= full, "vào lại")
    }

    @Test
    fun `mat moi vao canh thi hien dan, hai lan thay cung mot mat chi tinh mot`() {
        val t = started()
        t.faces(listOf(face(), face(0.505f)), w, h)
        assertEquals(1, t.faceCount)
        t.faces(listOf(face(), SyntheticFace.frontal(0.85f, 0.8f, 0.5f)), w, h)
        assertEquals(2, t.faceCount)
    }

    @Test
    fun `mat dung yen bot rung, mat di chuyen thi theo kip`() {
        val still = started()
        still.faces(listOf(face(0.502f)), w, h)
        assertEquals(0.5f, still.boxes(w, h)[0].let { (it.x + it.w / 2) / w }, 0.0015f)
        val moving = started()
        moving.faces(listOf(face(0.55f)), w, h)
        assertEquals(0.55f, moving.boxes(w, h)[0].let { (it.x + it.w / 2) / w }, 0.001f)
    }

    @Test
    fun `doi canh moi tinh la cat, lia may va doi sang nhe thi khong`() {
        val t = SkinTracker()
        assertTrue(t.isCut(frame(), w, h))
        assertFalse(t.isCut(frame(cx = 0.53f, armX = 26), w, h))
        assertTrue(t.isCut(IntArray(w * h) { 0xFFF0F0E8.toInt() }, w, h))
        assertFalse(t.isCut(IntArray(w * h) { 0xFFE0E0D8.toInt() }, w, h))
    }

    @Test
    fun `ngoai phan that cua clip thi khong dung toi`() {
        val t = started()
        val m = t.masks(frame(), w, h, CropRect(0, 100, w, 80))
        assertEquals(0, m.at(35, 260))
        assertTrue(m.at(90, 130) > 200)
    }

    @Test
    fun `khung khong co nguoi thi mat na trong`() {
        val t = SkinTracker()
        val f = IntArray(w * h) { wall }
        t.isCut(f, w, h)
        t.faces(emptyList(), w, h)
        t.skin(SkinProb(64, 64, FloatArray(64 * 64)), f, w, h)
        val m = t.masks(f, w, h)
        assertTrue(m.masks.skin.all { it.toInt() == 0 })
        assertEquals(0.004f, m.radiusNorm)
    }

    @Test
    fun `ke hoach chi co da, rang, mat`() {
        val m = started().masks(frame(), w, h)
        val p = EditParams(null, mapOf(Adjust.SKIN_SMOOTH to 40f, Adjust.TEETH_WHITEN to 20f, Adjust.FACE_SLIM to 80f, Adjust.LEG_LENGTHEN to 50f))
        val plan = m.plan(p)
        assertTrue(plan.ops.isEmpty() && plan.legs == null && !plan.hasClothes)
        assertEquals(40f, plan.smoothAll)
        assertTrue(plan.hasFeatures && !plan.isIdentity)
        assertFalse(LiveSkin.wanted(EditParams(null, mapOf(Adjust.FACE_SLIM to 80f))))
        assertTrue(LiveSkin.wanted(p))
        assertTrue(m.plan(EditParams(null, emptyMap())).isIdentity)
    }
}
