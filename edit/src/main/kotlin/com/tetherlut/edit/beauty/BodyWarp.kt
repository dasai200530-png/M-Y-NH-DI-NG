package com.tetherlut.edit.beauty

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams

/** Kế hoạch bóp thân, eo, tay (công thức mục 2–3 của kế hoạch 4). Tọa độ trả về theo pixel ảnh w x h. */
object BodyWarpPlanner {
    /** Trần số phép thân/tay (R2); vượt thì bỏ cả người, thân ngắn nhất trước. */
    const val MAX_OPS = 128

    fun plan(
        bodies: List<BodyData>,
        cat: CategoryMask,
        p: EditParams,
        w: Int,
        h: Int,
        log: (String) -> Unit = {},
    ): List<WarpOp> {
        if (w <= 0 || h <= 0) return emptyList()
        val sorted = bodies.sortedLeftToRight()
        val perPerson = ArrayList<List<WarpOp>>(sorted.size)
        val torsoLen = ArrayList<Float>(sorted.size)
        for ((k, b) in sorted.withIndex()) {
            val slim = (p.forPerson(k, Adjust.BODY_SLIM) / 100f).coerceIn(0f, 1f)
            val waist = (p.forPerson(k, Adjust.WAIST_SLIM) / 100f).coerceIn(0f, 1f)
            val arm = (p.forPerson(k, Adjust.ARM_SLIM) / 100f).coerceIn(0f, 1f)
            var ops: List<WarpOp> = emptyList()
            if (slim > 0f || waist > 0f || arm > 0f) {
                try {
                    val sc = Scan(cat, w, h)
                    val r = ArrayList<WarpOp>()
                    if (slim > 0f || waist > 0f) r += torso(b, sc, slim, waist, k, log)
                    if (arm > 0f) {
                        r += arm(b, sc, PoseMesh.L_SHOULDER, PoseMesh.L_ELBOW, PoseMesh.L_WRIST, arm)
                        r += arm(b, sc, PoseMesh.R_SHOULDER, PoseMesh.R_ELBOW, PoseMesh.R_WRIST, arm)
                    }
                    if (r.all { finite(it) }) ops = r else log("Body: person ${k + 1} has non-finite ops, skipped")
                } catch (e: Exception) {
                    log("Body: person ${k + 1} failed (${e.message}), skipped")
                }
            }
            perPerson += ops
            torsoLen += torsoLength(b, w, h)
        }
        var total = perPerson.sumOf { it.size }
        if (total <= MAX_OPS) return perPerson.flatten()
        val before = total
        val keep = perPerson.toMutableList()
        var dropped = 0
        for (k in sorted.indices.sortedBy { torsoLen[it] }) {
            if (total <= MAX_OPS) break
            if (keep[k].isEmpty()) continue
            total -= keep[k].size
            keep[k] = emptyList()
            dropped++
        }
        log("Body: $before ops exceed $MAX_OPS, dropped $dropped smallest person(s), $total ops left")
        return keep.flatten()
    }

    /**
     * Người nghiêng (không bóp thân/eo): 4 điểm vai/hông thấy được và `|P11 − P12| < 0.25·T` (T = độ dài thân, px của
     * ảnh [w] x [h]). Thiếu điểm thân → false (thân bị bỏ qua vì lý do khác).
     */
    fun isSidePose(b: BodyData, w: Int, h: Int): Boolean {
        val ids = intArrayOf(PoseMesh.L_SHOULDER, PoseMesh.R_SHOULDER, PoseMesh.L_HIP, PoseMesh.R_HIP)
        if (!ids.all { b.visible(it) }) return false
        val t = torsoLength(b, w, h)
        if (!(t > 1e-3f)) return false
        val shoulderW = (b.point(PoseMesh.L_SHOULDER, w, h) - b.point(PoseMesh.R_SHOULDER, w, h)).length()
        return shoulderW < 0.25f * t
    }

    private fun finite(op: WarpOp): Boolean =
        op is WarpOp.Move && op.c.x.isFinite() && op.c.y.isFinite() && op.r.isFinite() &&
            op.v.x.isFinite() && op.v.y.isFinite()

    private fun torsoLength(b: BodyData, w: Int, h: Int): Float {
        val ids = intArrayOf(PoseMesh.L_SHOULDER, PoseMesh.R_SHOULDER, PoseMesh.L_HIP, PoseMesh.R_HIP)
        if (!ids.all { b.visible(it) }) return 0f
        val t = (mid(b, PoseMesh.L_HIP, PoseMesh.R_HIP, w, h) - mid(b, PoseMesh.L_SHOULDER, PoseMesh.R_SHOULDER, w, h)).length()
        return if (t.isFinite()) t else 0f
    }

    private fun mid(b: BodyData, i: Int, j: Int, w: Int, h: Int) = (b.point(i, w, h) + b.point(j, w, h)) * 0.5f

    /** Quét viền: đổi giữa px ảnh và px mặt nạ, bước 1 ô mặt nạ. */
    private class Scan(val cat: CategoryMask, val w: Int, val h: Int) {
        private val sx = cat.w.toFloat() / w
        private val sy = cat.h.toFloat() / h

        /** Viền (px ảnh) từ [from] theo hướng đơn vị [dir] (px ảnh), tối đa [maxDist] (px ảnh). */
        fun edge(from: Vec2, dir: Vec2, maxDist: Float): Vec2? {
            val dm = Vec2(dir.x * sx, dir.y * sy)
            val len = dm.length()
            if (len < 1e-9f || !len.isFinite()) return null
            val e = Silhouette.edge(cat, Vec2(from.x * sx, from.y * sy), dm * (1f / len), maxDist * len) ?: return null
            return Vec2(e.x / sx, e.y / sy)
        }
    }

    private fun torso(b: BodyData, sc: Scan, slim: Float, waist: Float, k: Int, log: (String) -> Unit): List<WarpOp> {
        val ids = intArrayOf(PoseMesh.L_SHOULDER, PoseMesh.R_SHOULDER, PoseMesh.L_HIP, PoseMesh.R_HIP)
        if (!ids.all { b.visible(it) }) return emptyList()
        val w = sc.w
        val h = sc.h
        val s = mid(b, PoseMesh.L_SHOULDER, PoseMesh.R_SHOULDER, w, h)
        val hip = mid(b, PoseMesh.L_HIP, PoseMesh.R_HIP, w, h)
        val axisV = hip - s
        val t = axisV.length()
        if (!(t > 1e-3f) || !t.isFinite()) return emptyList()
        if (isSidePose(b, w, h)) {
            log("Body: person ${k + 1} is turned (shoulder width < 0.25 * torso $t), no torso ops")
            return emptyList()
        }
        val a = axisV * (1f / t)
        val n = Vec2(-a.y, a.x)
        val sides = arrayOf(ArrayList<WarpOp.Move>(), ArrayList<WarpOp.Move>())
        val sideLen = floatArrayOf(0f, 0f)
        fun at(tt: Float, len: Float, r: Float) {
            val pt = s + axisV * tt
            val e1 = sc.edge(pt, n, 0.8f * t) ?: return
            val e2 = sc.edge(pt, -n, 0.8f * t) ?: return
            val wLoc = (e1 - e2).length()
            if (!(wLoc > 0f)) return
            val l = len * wLoc
            sides[0] += WarpOp.Move(e1, r * wLoc, -n * l)
            sides[1] += WarpOp.Move(e2, r * wLoc, n * l)
            for (i in 0..1) if (l > sideLen[i]) sideLen[i] = l
        }
        if (slim > 0f) for (tt in floatArrayOf(0.35f, 0.62f, 0.9f)) at(tt, 0.04f * slim, 0.5f)
        if (waist > 0f) at(0.62f, 0.05f * waist, 0.35f)
        return (0..1).flatMap { WarpPlanner.normalized(sides[it], sideLen[it]) }
    }

    private fun arm(b: BodyData, sc: Scan, si: Int, ei: Int, wi: Int, arm: Float): List<WarpOp> {
        if (!b.visible(si) || !b.visible(ei) || !b.visible(wi)) return emptyList()
        val sh = b.point(si, sc.w, sc.h)
        val el = b.point(ei, sc.w, sc.h)
        val wr = b.point(wi, sc.w, sc.h)
        val group = ArrayList<WarpOp.Move>()
        var gl = 0f
        fun seg(from: Vec2, to: Vec2, f: Float) {
            val v = to - from
            val len = v.length()
            if (!(len > 1e-3f) || !len.isFinite()) return
            val dir = v * (1f / len)
            val n = Vec2(-dir.y, dir.x)
            val pt = from + v * f
            val e1 = sc.edge(pt, n, 0.6f * len)
            val e2 = sc.edge(pt, -n, 0.6f * len)
            // wLoc = distance between the two edges; with a single edge (arm against the body) 2 * |E - P|.
            val wLoc = if (e1 != null && e2 != null) {
                (e1 - e2).length()
            } else {
                val e = e1 ?: e2 ?: return
                minOf(2f * (e - pt).length(), 0.4f * len)
            }
            if (!(wLoc > 0f)) return
            val l = 0.06f * arm * wLoc
            if (e1 != null) group += WarpOp.Move(e1, 0.6f * wLoc, -n * l)
            if (e2 != null) group += WarpOp.Move(e2, 0.6f * wLoc, n * l)
            if (l > gl) gl = l
        }
        seg(sh, el, 0.3f)
        seg(sh, el, 0.6f)
        seg(el, wr, 0.4f)
        return WarpPlanner.normalized(group, gl)
    }
}
