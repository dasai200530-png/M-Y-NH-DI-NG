package com.tetherlut.edit.beauty

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class WarpTest {
    private val w = 1000
    private val h = 1000
    private val face = SyntheticFace.frontal()

    private fun params(vararg v: Pair<Adjust, Float>, faces: Map<Int, Map<Adjust, Float>> = emptyMap()) =
        EditParams(null, mapOf(*v), faces)

    private fun disp(x: Float, y: Float, ops: List<WarpOp>): FloatArray =
        FloatArray(2).also { WarpField.displacement(x, y, ops, it) }

    @Test
    fun allZeroGivesNoOpsAndNoDisplacement() {
        val ops = WarpPlanner.plan(listOf(face), EditParams.DEFAULT, w, h)
        assertTrue(ops.isEmpty())
        val d = disp(405f, 420f, ops)
        assertEquals(0f, d[0]); assertEquals(0f, d[1])
    }

    @Test
    fun eyeEnlargeMakesTwoScaleOps() {
        val ops = WarpPlanner.plan(listOf(face), params(Adjust.EYE_ENLARGE to 100f), w, h)
        assertEquals(2, ops.size)
        val scales = ops.map { it as WarpOp.Scale }
        scales.forEach { assertEquals(0.25f, it.a, 1e-6f) }
        assertEquals(1.6f * 90f, scales[0].r, 1e-2f)
        assertEquals(1.6f * 90f, scales[1].r, 1e-2f)
        val s = scales[0]
        // 0.5R to the right of the iris: source sample is closer to the center.
        val px = s.c.x + 0.5f * s.r
        val d = disp(px, s.c.y, listOf(s))
        val q = px + d[0]
        assertTrue(abs(q - s.c.x) < abs(px - s.c.x))
        // outside R: no displacement
        val o = disp(s.c.x + s.r + 1f, s.c.y, listOf(s))
        assertEquals(0f, o[0]); assertEquals(0f, o[1])
    }

    private fun assertInward(f: FaceData, op: WarpOp.Move, len: Float, r: Float) {
        assertEquals(len, op.v.length(), 1e-3f)
        assertEquals(r, op.r, 1e-3f)
        val top = f.point(168, w, h)
        val axis = f.point(152, w, h) - top
        // perpendicular to the axis
        assertEquals(0f, op.v.dot(axis) / (op.v.length() * axis.length()), 1e-4f)
        val proj = top + axis * ((op.c - top).dot(axis) / axis.dot(axis))
        assertTrue(op.v.dot(proj - op.c) > 0f)
    }

    @Test
    fun faceSlimMakesSixMovesTowardAxis() {
        val wf = face.widthPx(w, h)
        val ops = WarpPlanner.plan(listOf(face), params(Adjust.FACE_SLIM to 100f), w, h)
        assertEquals(6, ops.size)
        ops.forEach { assertInward(face, it as WarpOp.Move, 0.06f * wf, 0.35f * wf) }
        val half = WarpPlanner.plan(listOf(face), params(Adjust.FACE_SLIM to 50f), w, h)
        assertEquals(0.03f * wf, (half[0] as WarpOp.Move).v.length(), 1e-3f)
    }

    @Test
    fun tiltedFaceStillMovesInward() {
        val tilted = SyntheticFace.rotated(face, 20.0)
        val wf = tilted.widthPx(w, h)
        val ops = WarpPlanner.plan(listOf(tilted), params(Adjust.FACE_SLIM to 100f), w, h)
        assertEquals(6, ops.size)
        ops.forEach { assertInward(tilted, it as WarpOp.Move, 0.06f * wf, 0.35f * wf) }
    }

    @Test
    fun chinVAndNoseSlim() {
        val wf = face.widthPx(w, h)
        val chin = WarpPlanner.plan(listOf(face), params(Adjust.CHIN_V to 100f), w, h)
        assertEquals(2, chin.size)
        chin.forEach { assertInward(face, it as WarpOp.Move, 0.05f * wf, 0.25f * wf) }
        val nose = WarpPlanner.plan(listOf(face), params(Adjust.NOSE_SLIM to 100f), w, h)
        assertEquals(2, nose.size)
        nose.forEach { assertInward(face, it as WarpOp.Move, 0.03f * wf, 0.12f * wf) }
    }

    @Test
    fun landmarkOnAxisSkipsOp() {
        val a = face.landmarks.copyOf()
        a[2 * 48] = a[2 * 168]
        a[2 * 48 + 1] = 0.6f
        val ops = WarpPlanner.plan(listOf(FaceData(a)), params(Adjust.NOSE_SLIM to 100f), w, h)
        assertEquals(1, ops.size)
    }

    @Test
    fun capsAtMaxOpsDroppingSmallestFacesAndLogs() {
        val faces = (0 until 7).map { SyntheticFace.frontal(cx = 0.1f + 0.13f * it, scale = 0.3f + 0.05f * it) }
        val p = params(
            Adjust.EYE_ENLARGE to 100f, Adjust.FACE_SLIM to 100f, Adjust.CHIN_V to 100f, Adjust.NOSE_SLIM to 100f,
        )
        val logs = mutableListOf<String>()
        val ops = WarpPlanner.plan(faces, p, w, h) { logs += it }
        assertEquals(60, ops.size)
        assertTrue(logs.isNotEmpty())
        // whole faces are dropped, smallest first
        val counts = faces.map { f -> WarpPlanner.plan(listOf(f), p, w, h).count { it in ops } }
        assertEquals(listOf(0, 0, 12, 12, 12, 12, 12), counts)
        assertTrue(counts.all { it == 0 || it == 12 })
    }

    @Test
    fun sortedLeftToRightIsStable() {
        val a = SyntheticFace.frontal(cx = 0.8f)
        val b = SyntheticFace.frontal(cx = 0.2f)
        val c = SyntheticFace.frontal(cx = 0.5f)
        val d = SyntheticFace.frontal(cx = 0.5f)
        assertEquals(listOf(b, c, a), listOf(a, b, c).sortedLeftToRight())
        val sorted = listOf(c, a, d).sortedLeftToRight()
        assertTrue(sorted[0] === c && sorted[1] === d && sorted[2] === a)
    }

    @Test
    fun boundIsSumAndDominatesDisplacement() {
        val p = params(
            Adjust.EYE_ENLARGE to 100f, Adjust.FACE_SLIM to 100f, Adjust.CHIN_V to 100f, Adjust.NOSE_SLIM to 100f,
        )
        val ops = WarpPlanner.plan(listOf(face), p, w, h)
        val expected = ops.sumOf {
            when (it) {
                is WarpOp.Scale -> (it.a * it.r).toDouble()
                is WarpOp.Move -> it.v.length().toDouble()
            }
        }.toFloat()
        assertEquals(expected, WarpField.bound(ops), 1e-3f)
        val out = FloatArray(2)
        var y = 0f
        while (y <= h) {
            var x = 0f
            while (x <= w) {
                WarpField.displacement(x, y, ops, out)
                assertTrue(Math.hypot(out[0].toDouble(), out[1].toDouble()) <= WarpField.bound(ops) + 1e-3)
                x += 7f
            }
            y += 7f
        }
    }

    @Test
    fun perFaceValuesOverrideGlobal() {
        val faces = listOf(face, SyntheticFace.frontal(cx = 0.8f, scale = 0.3f))
        val p = params(Adjust.FACE_SLIM to 0f, faces = mapOf(0 to mapOf(Adjust.FACE_SLIM to 100f)))
        val ops = WarpPlanner.plan(faces, p, w, h)
        assertEquals(6, ops.size)
        val xs = ops.map { it.c.x }
        assertTrue(xs.all { it < 700f })
    }

    @Test
    fun faceDataEqualsByContent() {
        val a = SyntheticFace.frontal()
        val b = SyntheticFace.frontal()
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertNotEquals(a, SyntheticFace.frontal(cx = 0.4f))
    }
}
