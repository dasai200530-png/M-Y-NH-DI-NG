package com.tetherlut.edit.beauty

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

sealed interface WarpOp {
    val c: Vec2
    val r: Float

    data class Scale(override val c: Vec2, override val r: Float, val a: Float) : WarpOp
    data class Move(override val c: Vec2, override val r: Float, val v: Vec2) : WarpOp
}

object WarpPlanner {
    const val MAX_OPS = 64

    /**
     * Ops in pixels of a w x h image. Face k in [faces] uses per-face value k. A turned face
     * (`FaceData.isFrontal` false) gets no op.
     */
    fun plan(faces: List<FaceData>, p: EditParams, w: Int, h: Int, log: (String) -> Unit = {}): List<WarpOp> {
        val perFace = faces.mapIndexed { k, f ->
            if (f.isFrontal(w, h)) {
                planFace(f, k, p, w, h)
            } else {
                log("Warp: face ${k + 1} is turned (yaw ratio ${f.yawRatio(w, h)}), no warp")
                emptyList()
            }
        }
        var total = perFace.sumOf { it.size }
        if (total <= MAX_OPS) return perFace.flatten()
        val before = total
        val keep = perFace.toMutableList()
        var dropped = 0
        for (k in faces.indices.sortedBy { faces[it].widthPx(w, h) }) {
            if (total <= MAX_OPS) break
            if (keep[k].isEmpty()) continue
            total -= keep[k].size
            keep[k] = emptyList()
            dropped++
        }
        log("Warp: $before ops exceed $MAX_OPS, dropped $dropped smallest face(s), $total ops left")
        return keep.flatten()
    }

    private fun planFace(f: FaceData, k: Int, p: EditParams, w: Int, h: Int): List<WarpOp> {
        val ops = ArrayList<WarpOp>(12)
        val wf = f.widthPx(w, h)

        fun pt(i: Int) = f.point(i, w, h)

        val eye = (p.forFace(k, Adjust.EYE_ENLARGE) / 100f).coerceIn(0f, 1f)
        if (eye > 0f) {
            val lenR = (pt(FaceMesh.EYE_CORNER_R_OUTER) - pt(FaceMesh.EYE_CORNER_R_INNER)).length()
            val lenL = (pt(FaceMesh.EYE_CORNER_L_OUTER) - pt(FaceMesh.EYE_CORNER_L_INNER)).length()
            ops += WarpOp.Scale(pt(FaceMesh.IRIS_R), 1.6f * lenR, 0.18f * eye)
            ops += WarpOp.Scale(pt(FaceMesh.IRIS_L), 1.6f * lenL, 0.18f * eye)
        }

        val top = pt(FaceMesh.AXIS_TOP)
        val axis = pt(FaceMesh.CHIN) - top
        val axisLen2 = axis.dot(axis)

        // Move ops at landmarks [ids], vectors toward the (infinite) axis line; a landmark on the axis is skipped.
        fun inward(ids: IntArray, len: Float, r: Float): List<WarpOp.Move> {
            if (axisLen2 < 1e-12f) return emptyList()
            return ids.asList().mapNotNull { i ->
                val l = pt(i)
                val proj = top + axis * ((l - top).dot(axis) / axisLen2)
                val to = proj - l
                val d = to.length()
                if (d < 1e-6f) null else WarpOp.Move(l, r, to * (len / d))
            }
        }

        val slim = (p.forFace(k, Adjust.FACE_SLIM) / 100f).coerceIn(0f, 1f)
        if (slim > 0f) {
            ops += normalized(inward(FaceMesh.JAW_R, 0.06f * slim * wf, 0.22f * wf), 0.06f * slim * wf)
            ops += normalized(inward(FaceMesh.JAW_L, 0.06f * slim * wf, 0.22f * wf), 0.06f * slim * wf)
        }
        val chin = (p.forFace(k, Adjust.CHIN_V) / 100f).coerceIn(0f, 1f)
        if (chin > 0f) {
            val near = intArrayOf(FaceMesh.NEAR_CHIN_R, FaceMesh.NEAR_CHIN_L)
            ops += normalized(inward(near, 0.05f * chin * wf, 0.25f * wf), 0.05f * chin * wf)
        }
        val nose = (p.forFace(k, Adjust.NOSE_SLIM) / 100f).coerceIn(0f, 1f)
        if (nose > 0f) {
            ops += inward(intArrayOf(FaceMesh.NOSE_WING_R, FaceMesh.NOSE_WING_L), 0.03f * nose * wf, 0.12f * wf)
        }
        return ops
    }

    /**
     * Keeps the realised displacement of a group of overlapping Moves (jaw right, jaw left, chin) within the per-op
     * magnitude [len] instead of the sum of the overlaps:
     * 1. partition of unity at the centres: each V_i is divided by sum_j w(|C_i - C_j|, R_j) (the j = i term is 1);
     * 2. between two centres the weights still add up to more than at either centre, so the group's |d| is then
     *    sampled on a grid (step min R / 16) over the discs' bounding box and, if its peak exceeds [len], every V
     *    is scaled by len / peak.
     */
    internal fun normalized(group: List<WarpOp.Move>, len: Float): List<WarpOp.Move> {
        if (group.size < 2) return group
        val unity = group.map { op ->
            var s = 0f
            for (o in group) s += WarpField.weight((op.c - o.c).length(), o.r)
            op.copy(v = op.v * (1f / s))
        }
        val step = unity.minOf { it.r } / 16f
        if (step <= 0f) return unity
        val x1 = unity.maxOf { it.c.x + it.r }
        val y1 = unity.maxOf { it.c.y + it.r }
        val d = FloatArray(2)
        var peak = 0f
        var y = unity.minOf { it.c.y - it.r }
        while (y <= y1) {
            var x = unity.minOf { it.c.x - it.r }
            while (x <= x1) {
                WarpField.displacement(x, y, unity, d)
                peak = max(peak, hypot(d[0], d[1]))
                x += step
            }
            y += step
        }
        return if (peak <= len) unity else unity.map { it.copy(v = it.v * (len / peak)) }
    }
}

object WarpField {
    /** w(r, R) = (1 - (r/R)^2)^2 for r < R, else 0. */
    fun weight(r: Float, rad: Float): Float {
        if (r >= rad) return 0f
        val t = 1f - (r / rad) * (r / rad)
        return t * t
    }

    /**
     * Writes total displacement d(p) to out[0], out[1]; the source sample is p + d. [person] (0..1, the person
     * mask at p) scales every op's weight: background pixels (0) are not moved.
     */
    fun displacement(x: Float, y: Float, ops: List<WarpOp>, out: FloatArray, person: Float = 1f) {
        var dx = 0f
        var dy = 0f
        for (op in ops) {
            val px = x - op.c.x
            val py = y - op.c.y
            val wt = weight(hypot(px, py), op.r)
            if (wt == 0f) continue
            when (op) {
                is WarpOp.Scale -> {
                    dx -= px * op.a * wt
                    dy -= py * op.a * wt
                }
                is WarpOp.Move -> {
                    dx -= op.v.x * wt
                    dy -= op.v.y * wt
                }
            }
        }
        out[0] = dx * person
        out[1] = dy * person
    }

    /** Bound of one op's displacement: SCALE a*R, MOVE |V|. */
    private fun bound(op: WarpOp): Float = when (op) {
        is WarpOp.Scale -> abs(op.a) * op.r
        is WarpOp.Move -> op.v.length()
    }

    /** Sum of SCALE a*R and MOVE |V|: upper bound of |displacement|. */
    fun bound(ops: List<WarpOp>): Float {
        var s = 0f
        for (op in ops) s += bound(op)
        return s
    }

    /**
     * Tighter upper bound of |displacement| (person factor <= 1 keeps it valid): max over op i of the summed
     * bounds of every op j whose disc (C_j, R_j) intersects disc (C_i, R_i), i included. Every op moving a point p
     * has p inside its disc, so all of them intersect the disc of any one of them.
     */
    fun reach(ops: List<WarpOp>): Float {
        var best = 0f
        for (a in ops) {
            var s = 0f
            for (b in ops) if ((a.c - b.c).length() < a.r + b.r) s += bound(b)
            if (s > best) best = s
        }
        return best
    }
}
