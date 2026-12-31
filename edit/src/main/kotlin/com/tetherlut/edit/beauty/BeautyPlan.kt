package com.tetherlut.edit.beauty

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.PushStroke
import com.tetherlut.edit.RestoreDot
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Leg-lengthening remap (formula 4), all values normalized by the image height H: the stretch starts at [y0], the
 * ankles sit at [ya], the span y0..ya is stretched by [f] (> 1). The image height does not change.
 */
data class LegRemap(val y0: Float, val ya: Float, val f: Float)

/**
 * Resolution-independent beauty plan (controller ruling R1). Warp ops store `c` as (x/W, y/H) of the analyzed
 * image, `r` and `v` as fractions of its long edge L (Scale `a` unchanged); [radiusNorm] = rho / L.
 * Renderers convert to pixels of the image being drawn (Lr = max(Wr, Hr)): C = (c.x*Wr, c.y*Hr),
 * R = r*Lr, V = v*Lr, rho = radiusNorm*Lr.
 * [ops] = face ops + body/arm ops + push strokes (R2: at most 64 + 128 + 64).
 * [smoothFace] / [whitenFace] are indexed by face index k (mask faceId = k + 1).
 * Plan 4: [legs] (null = no stretch), [restores] (same normalized form as `RestoreDot`, at most 256), [clothes] = s
 * (0..1, CLOTHES_SMOOTH / 100), [clothesRadiusNorm] = rho_c / L, [legBlocked] = LEG_LENGTHEN > 0 but no room below the
 * feet (see [BeautyPlanner.legHint]).
 */
class BeautyPlan(
    val ops: List<WarpOp>,
    val masks: SkinMasks?,
    val smoothAll: Float,
    val whitenAll: Float,
    val smoothFace: FloatArray,
    val whitenFace: FloatArray,
    val radiusNorm: Float,
    val legs: LegRemap? = null,
    val restores: List<RestoreDot> = emptyList(),
    val clothes: Float = 0f,
    val clothesRadiusNorm: Float = 0f,
    val legBlocked: Boolean = false,
    /** Trắng răng / sáng mắt (0..100), như [whitenAll] / [whitenFace]. */
    val teethAll: Float = 0f,
    val eyesAll: Float = 0f,
    val teethFace: FloatArray = FloatArray(0),
    val eyesFace: FloatArray = FloatArray(0),
    /** Đều màu da (0..100), như [whitenAll] / [whitenFace]. */
    val evenAll: Float = 0f,
    val evenFace: FloatArray = FloatArray(0),
) {
    /** Bước đều màu da có việc làm. */
    val hasEven: Boolean get() = masks != null && (evenAll != 0f || evenFace.any { it != 0f })

    /** Bước răng / mắt có việc làm. */
    val hasFeatures: Boolean
        get() = masks != null && (teethAll != 0f || eyesAll != 0f || teethFace.any { it != 0f } || eyesFace.any { it != 0f })

    private val hasSkin: Boolean
        get() = masks != null &&
            (smoothAll != 0f || whitenAll != 0f || smoothFace.any { it != 0f } || whitenFace.any { it != 0f }) || hasEven || hasFeatures

    /** Clothes smoothing is active: s > 0 and a clothes mask exists. */
    val hasClothes: Boolean by lazy(LazyThreadSafetyMode.PUBLICATION) {
        masks != null && clothes > 0f && masks.clothes.size == masks.w * masks.h && masks.clothes.any { it.toInt() != 0 }
    }

    val isIdentity: Boolean get() = ops.isEmpty() && legs == null && !hasSkin && !hasClothes

    /** Ops converted to pixels of a w x h image. */
    fun pixelOps(w: Int, h: Int): List<WarpOp> {
        val l = max(w, h).toFloat()
        return ops.map {
            when (it) {
                is WarpOp.Scale -> it.copy(c = Vec2(it.c.x * w, it.c.y * h), r = it.r * l)
                is WarpOp.Move -> it.copy(c = Vec2(it.c.x * w, it.c.y * h), r = it.r * l, v = it.v * l)
            }
        }
    }

    /** Restore dots converted to pixels of a w x h image (centre (cx*w, cy*h), radius r*L). */
    fun pixelRestores(w: Int, h: Int): List<RestoreDot> {
        val l = max(w, h).toFloat()
        return restores.map { RestoreDot(it.cx * w, it.cy * h, it.r * l) }
    }

    /** Smoothing radius rho in pixels of a w x h image. */
    fun radiusPx(w: Int, h: Int): Float = radiusNorm * max(w, h)

    /** Bán kính lấy màu da xung quanh của bước đều màu, theo điểm ảnh của ảnh w x h. */
    fun evenRadiusPx(w: Int, h: Int): Float = radiusPx(w, h) * BeautyMath.EVEN_RADIUS

    /** Clothes smoothing radius rho_c in pixels of a w x h image. */
    fun clothesRadiusPx(w: Int, h: Int): Float = clothesRadiusNorm * max(w, h)

    /** Largest vertical displacement of the leg remap, at y1 = y0 + (ya - y0) f: (ya - y0)(f - 1) pixels of height h. */
    fun legShiftPx(h: Int): Float = legs?.let { (it.ya - it.y0) * (it.f - 1f) * h } ?: 0f

    /**
     * Tile margin: ceil(reach) + 2 + ceil(rho) + 1 pixels, reach = `WarpField.reach` (largest summed bound of the
     * ops whose discs overlap one op's disc, push strokes included, not the sum over every face) plus the leg remap's
     * largest vertical displacement. rho is the largest of the skin and (when active) clothes and even-tone radius.
     */
    fun marginPx(w: Int, h: Int): Int {
        var rho = radiusPx(w, h)
        if (hasClothes) rho = max(rho, clothesRadiusPx(w, h))
        if (hasEven) rho = max(rho, evenRadiusPx(w, h))
        return ceil(WarpField.reach(pixelOps(w, h)) + legShiftPx(h)).toInt() + 2 + ceil(rho).toInt() + 1
    }
}

object BeautyPlanner {
    internal const val RHO_FACE = 0.015f
    internal const val RHO_NO_FACE = 0.004f
    const val RHO_CLOTHES = 0.012f
    const val MAX_PUSH = 64
    const val MAX_RESTORES = 256
    /** Mỗi nét cọ đẩy dời tối đa nửa bán kính cọ (cũ 0.8 R: vài nét là kéo lệch hẳn một vùng). */
    const val PUSH_CLAMP = 0.5f
    private const val LEG_MAX_GAIN = 0.10f
    private const val LEG_MIN_GAP = 0.05f
    private const val LEG_MIN_F = 1.005f
    private const val DEFAULT_HIP_Y = 0.55f
    private const val DEFAULT_ANKLE_Y = 0.95f

    const val LEG_BLOCKED_HINT = "Không đủ khoảng trống dưới chân để kéo"

    /**
     * Điểm bắt đầu kéo chân tự động (y chuẩn hóa theo chiều cao ảnh): y hông thấp nhất (trung điểm 23/24 thấy được) của
     * mọi người; không có thì 0.55. UI dùng nó làm vị trí ban đầu của vạch "Chỉnh điểm bắt đầu".
     */
    fun autoLegStart(bodies: List<BodyData>): Float {
        var hipY = -1f
        for (b in bodies) {
            if (b.visible(PoseMesh.L_HIP) && b.visible(PoseMesh.R_HIP)) {
                hipY = max(hipY, (b.landmarks[3 * PoseMesh.L_HIP + 1] + b.landmarks[3 * PoseMesh.R_HIP + 1]) / 2f)
            }
        }
        return if (hipY >= 0f) hipY else DEFAULT_HIP_Y
    }

    /** UI hint of a plan: null unless the leg stretch was requested but blocked (feet too near the bottom edge). */
    fun legHint(plan: BeautyPlan): String? = if (plan.legBlocked) LEG_BLOCKED_HINT else null

    fun plan(analysis: PhotoAnalysis?, cat: CategoryMask?, p: EditParams, log: (String) -> Unit = {}): BeautyPlan {
        if (analysis == null) return BeautyPlan(emptyList(), null, 0f, 0f, FloatArray(0), FloatArray(0), 0f)
        val masks = cat?.let { SkinMask.build(it, analysis.faces, analysis.imageW, analysis.imageH) }
        return planWithMasks(analysis, masks, cat, p, log)
    }

    /**
     * Same as [plan] with skin masks already built by `SkinMask.build(cat, analysis.faces, imageW, imageH)`; the plan
     * keeps that [masks] instance, so callers can reuse one masks object for every plan of the same analysis. [cat]
     * (the category mask the masks came from) is needed for the body silhouette scans; null = no body ops.
     */
    fun planWithMasks(
        analysis: PhotoAnalysis,
        masks: SkinMasks?,
        cat: CategoryMask?,
        p: EditParams,
        log: (String) -> Unit = {},
    ): BeautyPlan {
        val iw = analysis.imageW
        val ih = analysis.imageH
        val l = max(iw, ih).toFloat()
        fun norm(it: WarpOp): WarpOp = when (it) {
            is WarpOp.Scale -> it.copy(c = Vec2(it.c.x / iw, it.c.y / ih), r = it.r / l)
            is WarpOp.Move -> it.copy(c = Vec2(it.c.x / iw, it.c.y / ih), r = it.r / l, v = it.v * (1f / l))
        }
        val ops = ArrayList<WarpOp>()
        WarpPlanner.plan(analysis.faces, p, iw, ih).mapTo(ops) { norm(it.gate()) }
        if (cat != null && analysis.bodies.isNotEmpty()) {
            try {
                // Mặt và thân: chỉ dời người, nền giữ thẳng. Cọ đẩy dời cả vùng (không bị nền đè mất).
                BodyWarpPlanner.plan(analysis.bodies, cat, p, iw, ih, log).mapTo(ops) { norm(it.gate()) }
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (t: Throwable) {
                log("Body: planning failed ($t), no body ops")
            }
        }
        ops += pushOps(p.pushes)

        val n = analysis.faces.size
        val smoothFace = FloatArray(n) { p.forFace(it, Adjust.SKIN_SMOOTH) }
        val whitenFace = FloatArray(n) { p.forFace(it, Adjust.SKIN_WHITEN) }
        val widths = analysis.faces.map { it.widthPx(iw, ih) }.sorted()
        val rho = if (widths.isEmpty()) {
            RHO_NO_FACE * l
        } else {
            val m = widths.size / 2
            RHO_FACE * if (widths.size % 2 == 1) widths[m] else (widths[m - 1] + widths[m]) / 2f
        }
        val s = (p[Adjust.LEG_LENGTHEN] / 100f).coerceIn(0f, 1f)
        val (legs, blocked) = if (s > 0f) legRemap(analysis, p, s) else (null to false)
        val clothes = (p[Adjust.CLOTHES_SMOOTH] / 100f).coerceIn(0f, 1f)
        return BeautyPlan(
            ops, masks, p[Adjust.SKIN_SMOOTH], p[Adjust.SKIN_WHITEN], smoothFace, whitenFace, rho / l,
            legs = legs,
            restores = p.restores.filter { it.cx.isFinite() && it.cy.isFinite() && it.r.isFinite() && it.r > 0f }
                .take(MAX_RESTORES),
            clothes = clothes,
            clothesRadiusNorm = RHO_CLOTHES,
            legBlocked = blocked,
            teethAll = p[Adjust.TEETH_WHITEN],
            eyesAll = p[Adjust.EYE_BRIGHTEN],
            teethFace = FloatArray(n) { p.forFace(it, Adjust.TEETH_WHITEN) },
            eyesFace = FloatArray(n) { p.forFace(it, Adjust.EYE_BRIGHTEN) },
            evenAll = p[Adjust.SKIN_EVEN],
            evenFace = FloatArray(n) { p.forFace(it, Adjust.SKIN_EVEN) },
        )
    }

    /** Formula 6: MOVE (c = start, R = brush radius, V = end - start clamped to |V| <= PUSH_CLAMP R); normalized form. */
    private fun pushOps(strokes: List<PushStroke>): List<WarpOp> {
        val out = ArrayList<WarpOp>()
        for (st in strokes) {
            if (out.size >= MAX_PUSH) break
            if (!(st.cx.isFinite() && st.cy.isFinite() && st.r.isFinite() && st.vx.isFinite() && st.vy.isFinite()) || st.r <= 0f) continue
            var vx = st.vx
            var vy = st.vy
            val len = hypot(vx, vy)
            val cap = PUSH_CLAMP * st.r
            if (len > cap) {
                vx *= cap / len
                vy *= cap / len
            }
            out += WarpOp.Move(Vec2(st.cx, st.cy), st.r, Vec2(vx, vy))
        }
        return out
    }

    /**
     * Formula 4. Returns (remap or null, blocked): blocked is true whenever no stretch is applied for lack of room: ya <= y0 + 0.05 H (also legStart >= ya) or
     * the room below the ankles gives f < 1.005. The caller only reports it when LEG_LENGTHEN > 0.
     */
    private fun legRemap(analysis: PhotoAnalysis, p: EditParams, s: Float): Pair<LegRemap?, Boolean> {
        var ankleY = -1f
        for (b in analysis.bodies) {
            for (i in 27..32) {   // ankles, heels, foot index (R6)
                if (b.visible(i)) ankleY = max(ankleY, b.landmarks[3 * i + 1])
            }
        }
        val y0 = p.legStart?.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: autoLegStart(analysis.bodies)
        val ya = if (ankleY >= 0f) ankleY else DEFAULT_ANKLE_Y
        if (!(ya > y0 + LEG_MIN_GAP)) return null to true
        val f = min(1f + LEG_MAX_GAIN * s, 1f + 0.13f * (1f - ya) / (ya - y0))   // R6: foot compression <= ~1.15
        if (!(f >= LEG_MIN_F)) return null to true
        return LegRemap(y0, ya, f) to false
    }
}
