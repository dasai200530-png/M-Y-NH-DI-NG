package com.tetherlut.edit.beauty

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import kotlin.math.abs
import kotlin.math.hypot

sealed interface WarpOp {
    val c: Vec2
    val r: Float

    data class Scale(override val c: Vec2, override val r: Float, val a: Float) : WarpOp
    data class Move(override val c: Vec2, override val r: Float, val v: Vec2) : WarpOp
}

object WarpPlanner {
    const val MAX_OPS = 64

    /** Ops in pixels of a w x h image. Face k in [faces] uses per-face value k. */
    fun plan(faces: List<FaceData>, p: EditParams, w: Int, h: Int, log: (String) -> Unit = {}): List<WarpOp> {
        val perFace = faces.mapIndexed { k, f -> planFace(f, k, p, w, h) }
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
            ops += WarpOp.Scale(pt(FaceMesh.IRIS_R), 1.6f * lenR, 0.25f * eye)
            ops += WarpOp.Scale(pt(FaceMesh.IRIS_L), 1.6f * lenL, 0.25f * eye)
        }

        val top = pt(FaceMesh.AXIS_TOP)
        val axis = pt(FaceMesh.CHIN) - top
        val axisLen2 = axis.dot(axis)

        // Move op at landmark i, vector toward the (infinite) axis line; skipped if on the axis.
        fun inward(i: Int, len: Float, r: Float) {
            if (axisLen2 < 1e-12f) return
            val l = pt(i)
            val proj = top + axis * ((l - top).dot(axis) / axisLen2)
            val to = proj - l
            val d = to.length()
            if (d < 1e-6f) return
            ops += WarpOp.Move(l, r, to * (len / d))
        }

        val slim = (p.forFace(k, Adjust.FACE_SLIM) / 100f).coerceIn(0f, 1f)
        if (slim > 0f) {
            for (i in FaceMesh.JAW_R + FaceMesh.JAW_L) inward(i, 0.06f * slim * wf, 0.35f * wf)
        }
        val chin = (p.forFace(k, Adjust.CHIN_V) / 100f).coerceIn(0f, 1f)
        if (chin > 0f) {
            inward(FaceMesh.NEAR_CHIN_R, 0.05f * chin * wf, 0.25f * wf)
            inward(FaceMesh.NEAR_CHIN_L, 0.05f * chin * wf, 0.25f * wf)
        }
        val nose = (p.forFace(k, Adjust.NOSE_SLIM) / 100f).coerceIn(0f, 1f)
        if (nose > 0f) {
            inward(FaceMesh.NOSE_WING_R, 0.03f * nose * wf, 0.12f * wf)
            inward(FaceMesh.NOSE_WING_L, 0.03f * nose * wf, 0.12f * wf)
        }
        return ops
    }
}

object WarpField {
    private fun weight(r: Float, rad: Float): Float {
        if (r >= rad) return 0f
        val t = 1f - (r / rad) * (r / rad)
        return t * t
    }

    /** Writes total displacement d(p) to out[0], out[1]; the source sample is p + d. */
    fun displacement(x: Float, y: Float, ops: List<WarpOp>, out: FloatArray) {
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
        out[0] = dx
        out[1] = dy
    }

    /** Sum of SCALE a*R and MOVE |V|: upper bound of |displacement|. */
    fun bound(ops: List<WarpOp>): Float {
        var s = 0f
        for (op in ops) {
            s += when (op) {
                is WarpOp.Scale -> abs(op.a) * op.r
                is WarpOp.Move -> op.v.length()
            }
        }
        return s
    }
}
