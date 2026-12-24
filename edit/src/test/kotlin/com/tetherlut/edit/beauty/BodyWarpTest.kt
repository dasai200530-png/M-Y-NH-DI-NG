package com.tetherlut.edit.beauty

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Synthetic person: rectangular torso, two arms hanging at the sides (image px). */
private class SynthPerson(
    val cx: Float,
    val top: Float = 200f,
    val t: Float = 350f,
    val armShift: Float = 0f,   // arm landmarks moved toward the torso by this much (off-centre in the arm)
    val sideView: Boolean = false,
    val hiddenElbowL: Boolean = false,
) {
    // S = (cx, top + 50), H = (cx, S.y + t); torso rect half width 0.43 t; arms at +-0.54 t, half width 0.086 t.
    val sy = top + 50f * t / 350f
    val halfTorso = 0.43f * t
    val armOff = 0.54f * t
    val armHalf = 0.086f * t

    fun body(w: Int, h: Int): BodyData {
        val lm = FloatArray(PoseMesh.COUNT * 3)
        fun set(i: Int, x: Float, y: Float, v: Float = 1f) {
            lm[3 * i] = x / w; lm[3 * i + 1] = y / h; lm[3 * i + 2] = v
        }
        val sw = if (sideView) 0.05f * t else armOff
        val ao = armOff - armShift
        set(PoseMesh.L_SHOULDER, cx - sw + armShift, sy)
        set(PoseMesh.R_SHOULDER, cx + sw - armShift, sy)
        set(PoseMesh.L_HIP, cx - 0.2f * t, sy + t)
        set(PoseMesh.R_HIP, cx + 0.2f * t, sy + t)
        set(PoseMesh.L_ELBOW, cx - ao, sy + 0.55f * t, if (hiddenElbowL) 0.2f else 1f)
        set(PoseMesh.R_ELBOW, cx + ao, sy + 0.55f * t)
        set(PoseMesh.L_WRIST, cx - ao, sy + 1.1f * t)
        set(PoseMesh.R_WRIST, cx + ao, sy + 1.1f * t)
        return BodyData(lm)
    }

    fun paint(data: ByteArray, mw: Int, mh: Int, w: Int, h: Int, bridge: Boolean = false) {
        fun rect(x0: Float, x1: Float, y0: Float, y1: Float) {
            for (j in 0 until mh) for (i in 0 until mw) {
                val x = (i + 0.5f) * w / mw
                val y = (j + 0.5f) * h / mh
                if (x in x0..x1 && y in y0..y1) data[j * mw + i] = 2
            }
        }
        rect(cx - halfTorso, cx + halfTorso, top, sy + 1.0f * t)
        val ay0 = sy - 0.1f * t
        val ay1 = sy + 1.15f * t
        rect(cx - armOff - armHalf, cx - armOff + armHalf, ay0, ay1)
        rect(cx + armOff - armHalf, cx + armOff + armHalf, ay0, ay1)
        if (bridge) {
            rect(cx - armOff, cx - halfTorso, ay0, ay1)
            rect(cx + halfTorso, cx + armOff, ay0, ay1)
        }
    }
}

class BodyWarpTest {
    private val w = 1000
    private val h = 1000

    private fun mask(vararg ps: SynthPerson, mw: Int = 500, mh: Int = 500, bridge: Boolean = false, w: Int = this.w, h: Int = this.h): CategoryMask {
        val d = ByteArray(mw * mh)
        ps.forEach { it.paint(d, mw, mh, w, h, bridge) }
        return CategoryMask(mw, mh, d)
    }

    private fun params(vararg v: Pair<Adjust, Float>, people: Map<Int, Map<Adjust, Float>> = emptyMap()) =
        EditParams(null, mapOf(*v), people = people)

    private fun peak(ops: List<WarpOp>): Float {
        val d = FloatArray(2)
        var best = 0f
        var y = ops.minOf { it.c.y - it.r }
        while (y <= ops.maxOf { it.c.y + it.r }) {
            var x = ops.minOf { it.c.x - it.r }
            while (x <= ops.maxOf { it.c.x + it.r }) {
                WarpField.displacement(x, y, ops, d)
                best = maxOf(best, hypot(d[0], d[1]))
                x += 2f
            }
            y += 2f
        }
        return best
    }

    @Test
    fun silhouetteEdgeStopsAtLastPersonCell() {
        val data = ByteArray(10 * 10)
        for (x in 2..6) data[5 * 10 + x] = 1
        val m = CategoryMask(10, 10, data)
        val e = assertNotNull(Silhouette.edge(m, Vec2(4.5f, 5.5f), Vec2(1f, 0f), 10f))
        assertEquals(6.5f, e.x, 1e-4f); assertEquals(5.5f, e.y, 1e-4f)
        val l = assertNotNull(Silhouette.edge(m, Vec2(4.5f, 5.5f), Vec2(-1f, 0f), 10f))
        assertEquals(2.5f, l.x, 1e-4f)
        assertNull(Silhouette.edge(m, Vec2(4.5f, 5.5f), Vec2(1f, 0f), 1f))   // maxDist too short
        assertNull(Silhouette.edge(m, Vec2(0.5f, 0.5f), Vec2(1f, 0f), 5f))   // start is background
        // The image border is not a body edge: leaving the mask while still on a person gives no edge (I1).
        assertNull(Silhouette.edge(CategoryMask(3, 1, byteArrayOf(1, 1, 1)), Vec2(0.5f, 0.5f), Vec2(1f, 0f), 10f))
    }

    @Test
    fun silhouetteRejectsZeroDirAndInfiniteMaxDist() {
        val m = CategoryMask(3, 1, byteArrayOf(1, 1, 1))
        assertNull(Silhouette.edge(m, Vec2(1.5f, 0.5f), Vec2(0f, 0f), 10f))
        assertNull(Silhouette.edge(m, Vec2(1.5f, 0.5f), Vec2(1f, 0f), Float.POSITIVE_INFINITY))
        assertNull(Silhouette.edge(m, Vec2(1.5f, 0.5f), Vec2(1f, 0f), Float.NaN))
    }

    @Test
    fun oneEdgeArmWidthIsClampedWhenOffCentre() {
        val p = SynthPerson(500f, armShift = 0.2f * 350f)
        val ops = BodyWarpPlanner.plan(listOf(p.body(w, h)), mask(p, bridge = true), params(Adjust.ARM_SLIM to 100f), w, h)
        assertEquals(6, ops.size)
        val len = 0.55f * p.t
        for (op in ops) {
            op as WarpOp.Move
            assertTrue(op.r <= 0.6f * 0.4f * len * 1.001f, "R ${op.r}")
            assertTrue(op.v.length() <= BodyWarpPlanner.ARM_LEN * 0.4f * len * 1.001f, "|V| ${op.v.length()}")
        }
    }

    @Test
    fun anisotropicMaskKeepsPositionsWithinOneCell() {
        val p = SynthPerson(500f)
        val ops = BodyWarpPlanner.plan(
            listOf(p.body(w, h)), mask(p, mw = 500, mh = 250), params(Adjust.BODY_SLIM to 100f, Adjust.ARM_SLIM to 100f), w, h,
        )
        assertEquals(18, ops.size)
        val torso = ops.filter { abs(it.c.x - 500f) < p.halfTorso + 4f && abs(it.c.x - 500f) > p.halfTorso - 4f }
        assertEquals(6, torso.size)
        for (op in torso) {
            op as WarpOp.Move
            val edge = if (op.c.x < 500f) 500f - p.halfTorso else 500f + p.halfTorso
            assertEquals(edge, op.c.x, 2f)   // mask cell is 2 px wide
            if (op.c.x < 500f) assertTrue(op.v.x > 0f) else assertTrue(op.v.x < 0f)
        }
        val ys = torso.map { it.c.y }.distinct().sorted()
        assertEquals(3, ys.size)
        listOf(0.35f, 0.62f, 0.9f).forEachIndexed { i, t -> assertEquals(p.sy + t * p.t, ys[i], 4f) }   // cell is 4 px tall
        val arms = ops - torso.toSet()
        assertEquals(12, arms.size)
        arms.forEach { op ->
            op as WarpOp.Move
            val line = if (op.c.x < 500f) 500f - p.armOff else 500f + p.armOff
            assertTrue(op.v.x * (line - op.c.x) > 0f)
            assertEquals(line, op.c.x, p.armHalf + 2f)
        }
    }

    @Test
    fun slimPlusWaistKeepsPeakWithinWaistLength() {
        val p = SynthPerson(500f)
        val ops = BodyWarpPlanner.plan(listOf(p.body(w, h)), mask(p), params(Adjust.BODY_SLIM to 100f, Adjust.WAIST_SLIM to 100f), w, h)
        assertEquals(8, ops.size)
        val wLoc = 2f * p.halfTorso
        assertTrue(peak(ops) <= BodyWarpPlanner.WAIST_LEN * wLoc * 1.05f, "peak ${peak(ops)}")
        assertTrue(peak(ops) > BodyWarpPlanner.SLIM_LEN * wLoc)
    }

    @Test
    fun allZeroGivesNoOps() {
        val p = SynthPerson(500f)
        assertTrue(BodyWarpPlanner.plan(listOf(p.body(w, h)), mask(p), EditParams.DEFAULT, w, h).isEmpty())
    }

    @Test
    fun bodySlimMakesSixInwardOpsWithBoundedPeak() {
        val p = SynthPerson(500f)
        val ops = BodyWarpPlanner.plan(listOf(p.body(w, h)), mask(p), params(Adjust.BODY_SLIM to 100f), w, h)
        assertEquals(6, ops.size)
        val wLoc = 2f * p.halfTorso
        for (op in ops) {
            op as WarpOp.Move
            assertEquals(0.5f * wLoc, op.r, 0.02f * wLoc)
            if (op.c.x < 500f) assertTrue(op.v.x > 0f) else assertTrue(op.v.x < 0f)
            assertEquals(0f, op.v.y, 1e-3f)
            assertEquals(if (op.c.x < 500f) p.cx - p.halfTorso else p.cx + p.halfTorso, op.c.x, 4f)
        }
        val ys = ops.map { it.c.y }.distinct().sorted()
        assertEquals(3, ys.size)
        assertEquals(p.sy + 0.35f * p.t, ys[0], 3f)
        assertEquals(p.sy + 0.62f * p.t, ys[1], 3f)
        assertEquals(p.sy + 0.9f * p.t, ys[2], 3f)
        assertTrue(peak(ops) <= BodyWarpPlanner.SLIM_LEN * wLoc * 1.05f, "peak ${peak(ops)}")
        assertTrue(peak(ops) > 0.5f * BodyWarpPlanner.SLIM_LEN * wLoc)
    }

    @Test
    fun waistSlimOnlyAtT062() {
        val p = SynthPerson(500f)
        val ops = BodyWarpPlanner.plan(listOf(p.body(w, h)), mask(p), params(Adjust.WAIST_SLIM to 100f), w, h)
        assertEquals(2, ops.size)
        val wLoc = 2f * p.halfTorso
        ops.forEach {
            assertEquals(p.sy + 0.62f * p.t, it.c.y, 3f)
            assertEquals(0.35f * wLoc, it.r, 0.02f * wLoc)
            assertEquals(BodyWarpPlanner.WAIST_LEN * wLoc, (it as WarpOp.Move).v.length(), 0.02f * wLoc)
        }
    }

    @Test
    fun armSlimMovesTowardArmLine() {
        val p = SynthPerson(500f)
        val ops = BodyWarpPlanner.plan(listOf(p.body(w, h)), mask(p), params(Adjust.ARM_SLIM to 100f), w, h)
        assertEquals(12, ops.size)
        val wArm = 2f * p.armHalf
        for (op in ops) {
            op as WarpOp.Move
            val line = if (op.c.x < 500f) 500f - p.armOff else 500f + p.armOff
            // vector points at the arm line
            assertTrue(op.v.x * (line - op.c.x) > 0f, "op at ${op.c} v ${op.v}")
            assertEquals(0.6f * wArm, op.r, 0.05f * wArm)
        }
        assertTrue(peak(ops) <= BodyWarpPlanner.ARM_LEN * wArm * 1.1f, "peak ${peak(ops)}")
    }

    @Test
    fun armAgainstBodyHasNoInnerOps() {
        val p = SynthPerson(500f)
        val ops = BodyWarpPlanner.plan(listOf(p.body(w, h)), mask(p, bridge = true), params(Adjust.ARM_SLIM to 100f), w, h)
        assertEquals(6, ops.size)
        ops.forEach {
            // only the outer edge of each arm: left arm outer edge x < arm line, right arm outer edge x > arm line
            if (it.c.x < 500f) assertTrue(it.c.x < 500f - p.armOff) else assertTrue(it.c.x > 500f + p.armOff)
        }
    }

    @Test
    fun isSidePoseFollowsTheTorsoRule() {
        assertTrue(BodyWarpPlanner.isSidePose(SynthPerson(500f, sideView = true).body(w, h), w, h))
        assertFalse(BodyWarpPlanner.isSidePose(SynthPerson(500f).body(w, h), w, h))
        // Exactly at 0.25 T is not side (strict <); just under it is.
        val t = 350f
        fun shoulderWidth(width: Float): BodyData {
            val lm = SynthPerson(500f).body(w, h).landmarks.copyOf()
            lm[3 * PoseMesh.L_SHOULDER] = (500f - width / 2) / w
            lm[3 * PoseMesh.R_SHOULDER] = (500f + width / 2) / w
            return BodyData(lm)
        }
        assertFalse(BodyWarpPlanner.isSidePose(shoulderWidth(0.26f * t), w, h))
        assertTrue(BodyWarpPlanner.isSidePose(shoulderWidth(0.24f * t), w, h))
        // Torso points not visible: not reported as side (the torso is simply skipped elsewhere).
        val hidden = SynthPerson(500f, sideView = true).body(w, h).landmarks.copyOf()
        hidden[3 * PoseMesh.L_HIP + 2] = 0.1f
        assertFalse(BodyWarpPlanner.isSidePose(BodyData(hidden), w, h))
    }

    @Test
    fun sidePoseHasNoTorsoOps() {
        val p = SynthPerson(500f, sideView = true)
        val ops = BodyWarpPlanner.plan(listOf(p.body(w, h)), mask(p), params(Adjust.BODY_SLIM to 100f, Adjust.WAIST_SLIM to 100f), w, h)
        assertTrue(ops.isEmpty())
        val logs = ArrayList<String>()
        BodyWarpPlanner.plan(listOf(p.body(w, h)), mask(p), params(Adjust.BODY_SLIM to 100f), w, h) { logs += it }
        assertTrue(logs.isNotEmpty())
    }

    @Test
    fun hiddenElbowDropsThatArm() {
        val p = SynthPerson(500f, hiddenElbowL = true)
        val ops = BodyWarpPlanner.plan(listOf(p.body(w, h)), mask(p), params(Adjust.ARM_SLIM to 100f), w, h)
        assertEquals(6, ops.size)
        assertTrue(ops.all { it.c.x > 500f })
    }

    @Test
    fun hiddenHipDropsTorso() {
        val p = SynthPerson(500f)
        val b = p.body(w, h)
        b.landmarks[3 * PoseMesh.L_HIP + 2] = 0.1f
        assertTrue(BodyWarpPlanner.plan(listOf(b), mask(p), params(Adjust.BODY_SLIM to 100f), w, h).isEmpty())
    }

    @Test
    fun twoClosePersonsStaySeparatedByMaxDist() {
        val a = SynthPerson(500f)
        val b = SynthPerson(500f + 2f * 0.43f * 350f + 8f)   // torsos 8 px apart
        // Touching torsos (connected mask): no scan may cross into the neighbour, so no ops at all.
        val touching = SynthPerson(500f + 2f * 0.43f * 350f)
        val none = BodyWarpPlanner.plan(listOf(a.body(1400, h), touching.body(1400, h)), mask(a, touching, mw = 700, mh = 500, w = 1400), params(Adjust.BODY_SLIM to 100f), 1400, h)
        assertTrue(none.isEmpty(), "ops: $none")
        // Gap of 8 px: each person only gets its own edges. Person 0 (left) only, listed in reverse order.
        val only0 = params(Adjust.BODY_SLIM to 100f, people = mapOf(1 to mapOf(Adjust.BODY_SLIM to 0f)))
        val ops = BodyWarpPlanner.plan(listOf(b.body(1400, h), a.body(1400, h)), mask(a, b, mw = 700, mh = 500, w = 1400), only0, 1400, h)
        assertEquals(6, ops.size)
        val edgeA = a.cx + a.halfTorso
        assertTrue(ops.all { it.c.x <= edgeA + 4f }, "ops beyond own edge: ${ops.map { it.c.x }}")
    }

    @Test
    fun torsoCutByTheFrameGetsNoOps() {
        // Right half of the torso is outside the 1000 px frame: its right "edge" is the image border.
        val p = SynthPerson(900f)
        val ops = BodyWarpPlanner.plan(listOf(p.body(w, h)), mask(p), params(Adjust.BODY_SLIM to 100f, Adjust.WAIST_SLIM to 100f), w, h)
        assertTrue(ops.isEmpty(), "ops: $ops")
    }

    @Test
    fun neighbourWithinRadiusClampsRadiusAndVector() {
        val bw = 1400
        val a = SynthPerson(500f)
        val gap = 25f                                 // between a's arm outer edge and b's arm outer edge
        val bx0 = 500f + a.armOff + a.armHalf + gap + a.armOff + a.armHalf
        val b = SynthPerson(bx0)
        val m = mask(a, b, mw = 700, mh = 500, w = bw)
        val only0 = params(Adjust.BODY_SLIM to 100f, people = mapOf(1 to mapOf(Adjust.BODY_SLIM to 0f)))
        val ops = BodyWarpPlanner.plan(listOf(a.body(bw, h), b.body(bw, h)), m, only0, bw, h)
        assertEquals(6, ops.size)
        val right = ops.filter { it.c.x > 500f }.map { it as WarpOp.Move }
        assertEquals(3, right.size)
        val nb = 500f + a.armOff + a.armHalf + gap   // first neighbour pixel
        for (op in right) assertTrue(op.r <= nb - (500f + a.halfTorso) + 3f && op.r < 0.8f * 300f, "R ${op.r}")
        // The free (left) side keeps the full radius.
        assertTrue(ops.filter { it.c.x < 500f }.all { it.r > 0.4f * 2f * a.halfTorso })
        // Neighbour pixels (b's torso starts at a.cx + halfTorso + gap) are not displaced.
        val d = FloatArray(2)
        val bx = nb
        for (dy in floatArrayOf(0.35f, 0.62f, 0.9f)) {
            WarpField.displacement(bx + 1f, a.sy + dy * a.t, ops, d)
            assertTrue(hypot(d[0], d[1]) < 0.5f, "displacement ${d[0]},${d[1]}")
        }
        val free = ops.filter { it.c.x < 500f }.maxOf { (it as WarpOp.Move).v.length() }
        assertTrue(right.maxOf { it.v.length() } < free)
    }

    @Test
    fun capsAt128DroppingSmallestTorsoPerson() {
        val bw = 1400
        val ps = (0 until 7).map { SynthPerson(100f + it * 190f, top = 200f, t = if (it == 3) 90f else 100f + it) }
        val bodies = ps.map { it.body(bw, h) }
        val m = mask(*ps.toTypedArray(), mw = bw, mh = h, w = bw)
        val p = params(Adjust.BODY_SLIM to 100f, Adjust.WAIST_SLIM to 100f, Adjust.ARM_SLIM to 100f)
        val logs = ArrayList<String>()
        val ops = BodyWarpPlanner.plan(bodies, m, p, bw, h) { logs += it }
        assertTrue(ops.size <= BodyWarpPlanner.MAX_OPS && ops.size > 0, "size ${ops.size}")
        assertTrue(logs.any { "dropped 1" in it }, logs.toString())
        val cx3 = ps[3].cx
        assertTrue(ops.none { abs(it.c.x - cx3) < 0.8f * ps[3].t }, "person 4 should be dropped")
        // Everyone else kept.
        for (k in listOf(0, 1, 2, 4, 5, 6)) assertTrue(ops.any { abs(it.c.x - ps[k].cx) < 0.8f * ps[k].t })
    }
}
