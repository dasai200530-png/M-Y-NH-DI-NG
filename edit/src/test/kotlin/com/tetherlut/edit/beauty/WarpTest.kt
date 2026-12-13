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
        scales.forEach { assertEquals(WarpPlanner.EYE_A, it.a, 1e-6f) }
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

    /** Inward Move of length [len] (or at most [len] and more than half of it when [normalized]) and radius [r]. */
    private fun assertInward(f: FaceData, op: WarpOp.Move, len: Float, r: Float, normalized: Boolean = false) {
        if (normalized) {
            assertTrue(op.v.length() <= len + 1e-3f && op.v.length() > 0.5f * len, "|V| ${op.v.length()} vs $len")
        } else {
            assertEquals(len, op.v.length(), 1e-3f)
        }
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
        ops.forEach { assertInward(face, it as WarpOp.Move, WarpPlanner.SLIM_LEN * wf, 0.22f * wf, normalized = true) }
        val half = WarpPlanner.plan(listOf(face), params(Adjust.FACE_SLIM to 50f), w, h)
        for (i in ops.indices) {
            assertEquals((ops[i] as WarpOp.Move).v.length() / 2f, (half[i] as WarpOp.Move).v.length(), 1e-3f)
        }
    }

    @Test
    fun tiltedFaceStillMovesInward() {
        val tilted = SyntheticFace.rotated(face, 20.0)
        val wf = tilted.widthPx(w, h)
        val ops = WarpPlanner.plan(listOf(tilted), params(Adjust.FACE_SLIM to 100f), w, h)
        assertEquals(6, ops.size)
        ops.forEach { assertInward(tilted, it as WarpOp.Move, WarpPlanner.SLIM_LEN * wf, 0.22f * wf, normalized = true) }
    }

    /** Largest |d| on a 2 px grid over the face oval's box grown by [pad] px. */
    private fun maxDisplacement(ops: List<WarpOp>, pad: Float): Float {
        val xs = FaceMesh.OVAL.map { face.point(it, w, h).x }
        val ys = FaceMesh.OVAL.map { face.point(it, w, h).y }
        val out = FloatArray(2)
        var best = 0f
        var y = ys.min() - pad
        while (y <= ys.max() + pad) {
            var x = xs.min() - pad
            while (x <= xs.max() + pad) {
                WarpField.displacement(x, y, ops, out)
                best = maxOf(best, Math.hypot(out[0].toDouble(), out[1].toDouble()).toFloat())
                x += 2f
            }
            y += 2f
        }
        return best
    }

    @Test
    fun overlappingMovesStayWithinTheirMagnitude() {
        val wf = face.widthPx(w, h)
        val slim = WarpPlanner.plan(listOf(face), params(Adjust.FACE_SLIM to 100f), w, h)
        val slimMax = maxDisplacement(slim, 0.3f * wf)
        assertTrue(slimMax <= (WarpPlanner.SLIM_LEN + 0.005f) * wf, "face slim max |d| ${slimMax / wf} Wf")
        assertTrue(slimMax >= (WarpPlanner.SLIM_LEN - 0.01f) * wf, "face slim still slims: ${slimMax / wf} Wf")
        val chin = WarpPlanner.plan(listOf(face), params(Adjust.CHIN_V to 100f), w, h)
        val chinMax = maxDisplacement(chin, 0.3f * wf)
        assertTrue(chinMax <= (WarpPlanner.CHIN_LEN + 0.005f) * wf, "chin V max |d| ${chinMax / wf} Wf")
    }

    @Test
    fun eyeMagnificationAtIrisCentreIsCapped() {
        val ops = WarpPlanner.plan(listOf(face), params(Adjust.EYE_ENLARGE to 100f), w, h)
        val c = face.point(FaceMesh.IRIS_R, w, h)
        // Output step of 1 px around the iris centre maps to a source step of (1 + dd); magnification = 1 / that.
        val a = FloatArray(2).also { WarpField.displacement(c.x - 0.5f, c.y, ops, it) }
        val b = FloatArray(2).also { WarpField.displacement(c.x + 0.5f, c.y, ops, it) }
        val magnification = 1f / (1f + (b[0] - a[0]))
        assertTrue(magnification > 1.09f, "magnification $magnification")
        // a = EYE_A gives 1 / (1 - a) at the exact centre (0.11: 1.1236).
        assertTrue(magnification <= 1f / (1f - WarpPlanner.EYE_A) + 1e-3f, "magnification $magnification")
    }

    @Test
    fun turnedFaceGetsNoWarpButFrontalDoes() {
        assertTrue(face.isFrontal(w, h))
        val yawed = face.landmarks.copyOf()
        // Squash the right side: face edge 234 moves next to the nose tip (head turned).
        yawed[2 * FaceMesh.FACE_EDGE_R] = 0.45f
        val turned = FaceData(yawed)
        assertTrue(turned.yawRatio(w, h) < 0.4f)
        assertTrue(!turned.isFrontal(w, h))
        val p = params(
            Adjust.EYE_ENLARGE to 100f, Adjust.FACE_SLIM to 100f, Adjust.CHIN_V to 100f, Adjust.NOSE_SLIM to 100f,
        )
        assertTrue(WarpPlanner.plan(listOf(turned), p, w, h).isEmpty())
        assertEquals(12, WarpPlanner.plan(listOf(face), p, w, h).size)
        // Only the turned face is skipped.
        val two = WarpPlanner.plan(listOf(turned, SyntheticFace.frontal(cx = 0.8f, scale = 0.3f)), p, w, h)
        assertEquals(12, two.size)
        assertTrue(two.all { it.c.x > 700f })
    }

    @Test
    fun reachCountsOnlyOverlappingOps() {
        val a = WarpOp.Move(Vec2(100f, 100f), 50f, Vec2(3f, 0f))
        val b = WarpOp.Move(Vec2(160f, 100f), 50f, Vec2(4f, 0f)) // overlaps a
        val c = WarpOp.Move(Vec2(400f, 100f), 50f, Vec2(5f, 0f)) // alone
        assertEquals(7f, WarpField.reach(listOf(a, b)), 1e-5f)
        assertEquals(7f, WarpField.reach(listOf(a, b, c)), 1e-5f)
        assertEquals(12f, WarpField.bound(listOf(a, b, c)), 1e-5f)
        val big = WarpOp.Move(Vec2(400f, 100f), 50f, Vec2(9f, 0f))
        assertEquals(9f, WarpField.reach(listOf(a, b, big)), 1e-5f)
        assertEquals(0f, WarpField.reach(emptyList()), 0f)
    }

    @Test
    fun chinVAndNoseSlim() {
        val wf = face.widthPx(w, h)
        val chin = WarpPlanner.plan(listOf(face), params(Adjust.CHIN_V to 100f), w, h)
        assertEquals(2, chin.size)
        chin.forEach { assertInward(face, it as WarpOp.Move, WarpPlanner.CHIN_LEN * wf, 0.25f * wf, normalized = true) }
        val nose = WarpPlanner.plan(listOf(face), params(Adjust.NOSE_SLIM to 100f), w, h)
        assertEquals(2, nose.size)
        nose.forEach { assertInward(face, it as WarpOp.Move, WarpPlanner.NOSE_LEN * wf, 0.12f * wf) }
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
