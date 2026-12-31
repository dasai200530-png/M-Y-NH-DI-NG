package com.tetherlut.edit.beauty

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import kotlin.math.ceil
import kotlin.math.max

/**
 * Resolution-independent beauty plan (controller ruling R1). Warp ops store `c` as (x/W, y/H) of the analyzed
 * image, `r` and `v` as fractions of its long edge L (Scale `a` unchanged); [radiusNorm] = rho / L.
 * Renderers convert to pixels of the image being drawn (Lr = max(Wr, Hr)): C = (c.x*Wr, c.y*Hr),
 * R = r*Lr, V = v*Lr, rho = radiusNorm*Lr.
 * [smoothFace] / [whitenFace] are indexed by face index k (mask faceId = k + 1).
 */
class BeautyPlan(
    val ops: List<WarpOp>,
    val masks: SkinMasks?,
    val smoothAll: Float,
    val whitenAll: Float,
    val smoothFace: FloatArray,
    val whitenFace: FloatArray,
    val radiusNorm: Float,
) {
    private val hasSkin: Boolean
        get() = masks != null &&
            (smoothAll != 0f || whitenAll != 0f || smoothFace.any { it != 0f } || whitenFace.any { it != 0f })

    val isIdentity: Boolean get() = ops.isEmpty() && !hasSkin

    /** Ops converted to pixels of a w x h image. */
    fun pixelOps(w: Int, h: Int): List<WarpOp> {
        val l = max(w, h).toFloat()
        return ops.map {
            when (it) {
                is WarpOp.Scale -> WarpOp.Scale(Vec2(it.c.x * w, it.c.y * h), it.r * l, it.a)
                is WarpOp.Move -> WarpOp.Move(Vec2(it.c.x * w, it.c.y * h), it.r * l, it.v * l)
            }
        }
    }

    /** Smoothing radius rho in pixels of a w x h image. */
    fun radiusPx(w: Int, h: Int): Float = radiusNorm * max(w, h)

    /**
     * Tile margin: ceil(reach) + 2 + ceil(rho) + 1 pixels, reach = `WarpField.reach` (largest summed bound of the
     * ops whose discs overlap one op's disc), not the sum over every face.
     */
    fun marginPx(w: Int, h: Int): Int =
        ceil(WarpField.reach(pixelOps(w, h))).toInt() + 2 + ceil(radiusPx(w, h)).toInt() + 1
}

object BeautyPlanner {
    private const val RHO_FACE = 0.015f
    private const val RHO_NO_FACE = 0.004f

    fun plan(analysis: PhotoAnalysis?, cat: CategoryMask?, p: EditParams): BeautyPlan {
        if (analysis == null) return BeautyPlan(emptyList(), null, 0f, 0f, FloatArray(0), FloatArray(0), 0f)
        return planWithMasks(analysis, cat?.let { SkinMask.build(it, analysis.faces, analysis.imageW, analysis.imageH) }, p)
    }

    /**
     * Same as [plan] with skin masks already built by `SkinMask.build(cat, analysis.faces, imageW, imageH)`; the plan
     * keeps that [masks] instance, so callers can reuse one masks object for every plan of the same analysis.
     */
    fun planWithMasks(analysis: PhotoAnalysis, masks: SkinMasks?, p: EditParams): BeautyPlan {
        val iw = analysis.imageW
        val ih = analysis.imageH
        val l = max(iw, ih).toFloat()
        val ops = WarpPlanner.plan(analysis.faces, p, iw, ih).map {
            when (it) {
                is WarpOp.Scale -> WarpOp.Scale(Vec2(it.c.x / iw, it.c.y / ih), it.r / l, it.a)
                is WarpOp.Move -> WarpOp.Move(Vec2(it.c.x / iw, it.c.y / ih), it.r / l, it.v * (1f / l))
            }
        }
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
        return BeautyPlan(ops, masks, p[Adjust.SKIN_SMOOTH], p[Adjust.SKIN_WHITEN], smoothFace, whitenFace, rho / l)
    }
}
