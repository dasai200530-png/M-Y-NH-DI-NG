package com.tetherlut.edit.beauty

import com.tetherlut.edit.RestoreDot
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * CPU reference of the beauty pass (formulas 1, 3, 4); the GPU shader must match it.
 *
 * Pixel convention: pixel i covers [i, i+1), its centre is at continuous coordinate i + 0.5, i.e. at index
 * coordinate i. Continuous coordinate q maps to index coordinate q - 0.5. Bilinear sampling works in index
 * coordinates, clamped to [0, W-1] x [0, H-1]. The warp samples the source with Catmull-Rom instead ([sampleCubic]): bilinear
 * at sub-pixel positions softened every moved area. Mask planes are 0..255 bytes read bilinear (mask grid index
 * u * mw - 0.5, clamped) except the face id, read nearest (floor(u * mw), clamped).
 * - Warp: d(p) = warp(p) * sum of the gated ops + sum of the free ops at the pixel centre p = (x + 0.5, y + 0.5); person is read at
 *   u = (x + 0.5) / W (1 without masks).
 * - Skin steps: M, F and the face weight are read at the SOURCE position of the pixel, u = (x + d.x + 0.5) / W,
 *   so warped background never takes the skin mask of the face it replaced. Smoothing taps sample the warped
 *   image (kept as a float buffer) around the output pixel. smooth / whiten = all + (face[F-1] - all) * weight.
 * - Plan 4 (formulas 4-7): inverse order p -> p1 = [legInverse](p) -> d = sum(ops)(p1) * person(p1) * (1 - restore(p1))
 *   -> q = p1 + d; the pixel is read from q and all masks (skin, face, clothes) at q. After skin smoothing/whitening the
 *   clothes step blends towards the same 16-tap bilateral mean (rho_c, sigma 0.05, taps from the warped image) with
 *   k = 0.7 * s * Cm(q). With no legs, restores or clothes the output is bit-identical to plan 3.
 * Output is 8-bit, rounded.
 */
object BeautyMath {
    private const val SIGMA2 = 2f * 0.08f * 0.08f
    private const val CLOTHES_SIGMA2 = 2f * 0.05f * 0.05f
    private const val CLOTHES_GAIN = 0.6f
    private const val SMOOTH_MAX = 0.95f

    /**
     * Giữ vân da (bản tự nhiên): ngoài trung bình song phương rộng (rho) còn lấy một trung bình hẹp
     * (rho * [FINE], sigma 0.1); phần chi tiết nhỏ c - hẹp (lỗ chân lông, vân da) được cộng lại [TEXTURE_KEEP]
     * vào nền đã mịn, nên da đều màu mà không bị bệt, nhòe như nhựa. Shader dùng đúng các hằng này.
     * Chọn bằng cách đo (NaturalLookTest): vân còn 95 đến 107 % ở mọi cỡ mặt, vết loang nhạt đi bằng bản cũ; vòng hẹp nhỏ hơn
     * (0,12) làm mất tới 1/4 vân khi mặt nhỏ, vì vòng lấy mẫu chưa tới một điểm ảnh.
     */
    const val FINE = 0.35f
    private const val FINE_SIGMA2 = 2f * 0.1f * 0.1f
    const val TEXTURE_KEEP = 0.85f

    /**
     * Đều màu da: tỉ lệ R:G:B của điểm ảnh kéo về màu trung bình của da xung quanh trong vòng rho * [EVEN_RADIUS] (khoảng
     * 0,2 bề rộng mặt), kênh đỏ giữ nguyên. Chỗ ửng đỏ là do máu hút bớt lục và lam, kênh đỏ gần như không đổi: giữ đỏ, trả
     * lại lục và lam thì vết đỏ biến mất; giữ độ sáng thì vết đỏ thành chấm xám. Vân da, khối mặt còn trong kênh đỏ.
     * Môi, mắt, tóc, nền không góp màu (trọng số = mặt nạ da ở đúng điểm lấy mẫu), điểm quá khác (nốt ruồi, bóng đổ)
     * góp ít.
     */
    const val EVEN_RADIUS = 13f
    const val EVEN_SIGMA = 0.15f
    const val EVEN_MAX = 0.85f
    const val EVEN_MIN_RED = 0.001f
    private const val EVEN_SIGMA2 = 2f * EVEN_SIGMA * EVEN_SIGMA
    private const val WHITEN_GAIN = 0.18f
    private const val WHITEN_BLUE = 0.04f

    /** 16 smoothing taps (dx, dy) in units of rho: 8 at 0.5 and angle j*45, 8 at 1.0 and angle j*45+22.5. */
    private val TAPS: Array<FloatArray> = Array(16) { n ->
        val j = n % 8
        val a = if (n < 8) j * 45.0 else j * 45.0 + 22.5
        val r = if (n < 8) 0.5 else 1.0
        floatArrayOf((r * cos(a * PI / 180)).toFloat(), (r * sin(a * PI / 180)).toFloat())
    }

    fun render(src: IntArray, w: Int, h: Int, plan: BeautyPlan): IntArray {
        require(src.size == w * h) { "size mismatch" }
        if (plan.isIdentity) return src.copyOf()
        val n = w * h
        val ops = plan.pixelOps(w, h)
        val legs = plan.legs
        val dots = plan.pixelRestores(w, h)
        // Step 1: warp into float RGB (0..1), planar.
        val buf = FloatArray(n * 3)
        val d = FloatArray(2)
        val planar = FloatArray(n * 3)
        for (i in 0 until n) {
            val c = src[i]
            planar[3 * i] = ((c shr 16) and 0xFF) / 255f
            planar[3 * i + 1] = ((c shr 8) and 0xFF) / 255f
            planar[3 * i + 2] = (c and 0xFF) / 255f
        }
        val tmp = FloatArray(3)
        val masks = plan.masks
        // Displacement of every output pixel (person factor included), kept for the mask lookups of steps 3-4.
        val disp = if (ops.isEmpty() && legs == null) null else FloatArray(2 * n)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val o = 3 * (y * w + x)
                if (disp == null) {
                    buf[o] = planar[o]; buf[o + 1] = planar[o + 1]; buf[o + 2] = planar[o + 2]
                    continue
                }
                sourcePoint(x + 0.5f, y + 0.5f, w, h, ops, legs, dots, masks, d)
                disp[2 * (y * w + x)] = d[0]
                disp[2 * (y * w + x) + 1] = d[1]
                // q = p + d (continuous); index coordinate = q - 0.5 = x + d.
                sampleCubic(planar, w, h, x + d[0], y + d[1], tmp)
                buf[o] = tmp[0]; buf[o + 1] = tmp[1]; buf[o + 2] = tmp[2]
            }
        }
        val doSkin = masks != null &&
            (plan.smoothAll != 0f || plan.whitenAll != 0f || plan.smoothFace.any { it != 0f } || plan.whitenFace.any { it != 0f } ||
                plan.hasEven)
        val doClothes = plan.hasClothes
        val doFeatures = plan.hasFeatures
        val fc = FloatArray(3)
        val out = IntArray(n)
        val rho = plan.radiusPx(w, h)
        val rhoC = plan.clothesRadiusPx(w, h)
        val rhoE = plan.evenRadiusPx(w, h)
        val tap = FloatArray(3)
        val mean = FloatArray(3)
        val fine = FloatArray(3)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val o = 3 * (y * w + x)
                var r = buf[o]
                var g = buf[o + 1]
                var b = buf[o + 2]
                // Masks belong to the source pixel shown here: q = p + d(p) (leg remap included).
                val dx = disp?.get(2 * (y * w + x)) ?: 0f
                val dy = disp?.get(2 * (y * w + x) + 1) ?: 0f
                val u = (x + dx + 0.5f) / w
                val v = (y + dy + 0.5f) / h
                if (doSkin && masks != null) {
                    val m = samplePlane(masks, masks.skin, u, v)
                    if (m > 0f) {
                        val id = sampleFaceId(masks, u, v)
                        var smooth = plan.smoothAll
                        var whiten = plan.whitenAll
                        var even = plan.evenAll
                        if (id >= 1) {
                            // Feathered per-face value: all + (face - all) * weight (a face without a value: all).
                            val fw = samplePlane(masks, masks.faceWeight, u, v)
                            if (id - 1 < plan.smoothFace.size) {
                                smooth = plan.smoothAll + (plan.smoothFace[id - 1] - plan.smoothAll) * fw
                            }
                            if (id - 1 < plan.whitenFace.size) {
                                whiten = plan.whitenAll + (plan.whitenFace[id - 1] - plan.whitenAll) * fw
                            }
                            if (id - 1 < plan.evenFace.size) even = plan.evenAll + (plan.evenFace[id - 1] - plan.evenAll) * fw
                        }
                        if (smooth != 0f) {
                            bilateral(buf, w, h, x, y, rho, SIGMA2, r, g, b, tap, mean)
                            bilateral(buf, w, h, x, y, rho * FINE, FINE_SIGMA2, r, g, b, tap, fine)
                            val k = SMOOTH_MAX * smooth / 100f * m
                            // Nền mịn + vân da nhỏ giữ lại.
                            r += (mean[0] + (r - fine[0]) * TEXTURE_KEEP - r) * k
                            g += (mean[1] + (g - fine[1]) * TEXTURE_KEEP - g) * k
                            b += (mean[2] + (b - fine[2]) * TEXTURE_KEEP - b) * k
                        }
                        if (even != 0f) {
                            skinTone(buf, w, h, x, y, u, v, rhoE, masks, r, g, b, tap, mean)
                            if (mean[0] > EVEN_MIN_RED) {
                                // Màu da xung quanh, đưa về đúng mức đỏ của điểm này.
                                val gain = r / mean[0]
                                val k = EVEN_MAX * even / 100f * m
                                g += (mean[1] * gain - g) * k
                                b += (mean[2] * gain - b) * k
                            }
                        }
                        if (whiten != 0f) {
                            val t = whiten / 100f * m
                            r += (1f - r) * WHITEN_GAIN * t
                            g += (1f - g) * WHITEN_GAIN * t
                            b += (1f - b) * WHITEN_GAIN * t
                            b += WHITEN_BLUE * t * (1f - b)
                        }
                    }
                }
                if (doFeatures && masks != null) {
                    val tm = samplePlane(masks, masks.teeth, u, v)
                    val em = samplePlane(masks, masks.eyes, u, v)
                    if (tm > 0f || em > 0f) {
                        val id = sampleFaceId(masks, u, v)
                        var teeth = plan.teethAll
                        var eyes = plan.eyesAll
                        if (id >= 1) {
                            val fw = samplePlane(masks, masks.faceWeight, u, v)
                            if (id - 1 < plan.teethFace.size) teeth = plan.teethAll + (plan.teethFace[id - 1] - plan.teethAll) * fw
                            if (id - 1 < plan.eyesFace.size) eyes = plan.eyesAll + (plan.eyesFace[id - 1] - plan.eyesAll) * fw
                        }
                        fc[0] = r; fc[1] = g; fc[2] = b
                        if (tm > 0f && teeth != 0f) FeatureMath.teeth(fc, teeth, tm)
                        if (em > 0f && eyes != 0f) FeatureMath.eyes(fc, eyes, em)
                        r = fc[0]; g = fc[1]; b = fc[2]
                    }
                }
                if (doClothes && masks != null) {
                    // Formula 7: after skin smoothing/whitening, taps from the warped image, k = 0.7 s Cm(q).
                    val cm = samplePlane(masks, masks.clothes, u, v)
                    if (cm > 0f) {
                        bilateral(buf, w, h, x, y, rhoC, CLOTHES_SIGMA2, r, g, b, tap, mean)
                        bilateral(buf, w, h, x, y, rhoC * FINE, FINE_SIGMA2, r, g, b, tap, fine)
                        val k = CLOTHES_GAIN * plan.clothes * cm
                        // Nếp nhăn lớn đều đi, sợi vải nhỏ giữ lại (như da).
                        r += (mean[0] + (r - fine[0]) * TEXTURE_KEEP - r) * k
                        g += (mean[1] + (g - fine[1]) * TEXTURE_KEEP - g) * k
                        b += (mean[2] + (b - fine[2]) * TEXTURE_KEEP - b) * k
                    }
                }
                out[y * w + x] =(0xFF shl 24) or (to8(r) shl 16) or (to8(g) shl 8) or to8(b)
            }
        }
        return out
    }

    /**
     * Formula 5 inverse map of the pixel centre (px, py0) of an image of size w x h: p -> p1 = legInverse(p) ->
     * d = sum(ops)(p1) * person(p1) * (1 - restore(p1)); the pixel is read from q = p + d. Writes d (leg shift
     * included) to d[0], d[1]. [ops] and [dots] are in pixels of the w x h image, [legs] is normalized (as in the
     * plan), person comes from [masks] (null = 1). Shared by [render] and by grids of any other size (effects stage).
     */
    fun sourcePoint(
        px: Float, py0: Float, w: Int, h: Int, ops: List<WarpOp>, legs: LegRemap?, dots: List<RestoreDot>,
        masks: SkinMasks?, d: FloatArray,
    ) {
        var py = py0
        var legShift = 0f
        if (legs != null) {
            val p1y = legInverse(py, legs, h)
            legShift = p1y - py
            py = p1y
        }
        val person = if (masks == null) 1f else samplePlane(masks, masks.warp, px / w, py / h)
        WarpField.displacement(px, py, ops, d, person)
        if (dots.isNotEmpty()) {
            val keep = 1f - restoreAt(px, py, dots)
            d[0] *= keep
            d[1] *= keep
        }
        d[1] += legShift
    }

    /**
     * Formula 4 inverse, in pixels of an image of height [h]: output y -> intermediate y (x is unchanged).
     * y0 = legs.y0 h, ya = legs.ya h, y1 = y0 + (ya - y0) f; y < y0: y; y < y1: y0 + (y - y0) / f;
     * else ya + (y - y1) (h - ya) / (h - y1).
     */
    fun legInverse(y: Float, legs: LegRemap, h: Int): Float {
        val hh = h.toFloat()
        val y0 = legs.y0 * hh
        val ya = legs.ya * hh
        val y1 = y0 + (ya - y0) * legs.f
        if (y < y0) return y
        if (y < y1) return y0 + (y - y0) / legs.f
        if (hh - y1 <= 0f) return y
        return ya + (y - y1) * (hh - ya) / (hh - y1)
    }

    /** restore(p) = min(1, sum_j w(|p - c_j|, r_j)) over [dots] given in pixels. */
    fun restoreAt(x: Float, y: Float, dots: List<RestoreDot>): Float {
        var s = 0f
        for (d in dots) s += WarpField.weight(hypot(x - d.cx, y - d.cy), d.r)
        return min(1f, s)
    }

    /**
     * Edge-preserving mean of the 16 taps around pixel (x, y) (index coordinates) of [buf], taps at [rho] pixels,
     * range weight exp(-|tap - c|^2 / sigma2) against the centre colour (cr, cg, cb) (the centre has weight 1).
     * Used by skin smoothing (sigma2 = 2 * 0.08^2) and clothes smoothing (2 * 0.05^2). Result in out[0..2].
     */
    private fun bilateral(
        buf: FloatArray, w: Int, h: Int, x: Int, y: Int, rho: Float, sigma2: Float,
        cr: Float, cg: Float, cb: Float, tap: FloatArray, out: FloatArray,
    ) {
        var sr = cr
        var sg = cg
        var sb = cb
        var sw = 1f
        for (t in TAPS) {
            sample(buf, w, h, x + t[0] * rho, y + t[1] * rho, tap)
            val dr = tap[0] - cr
            val dg = tap[1] - cg
            val db = tap[2] - cb
            val wt = exp(-(dr * dr + dg * dg + db * db) / sigma2)
            sr += wt * tap[0]; sg += wt * tap[1]; sb += wt * tap[2]
            sw += wt
        }
        out[0] = sr / sw
        out[1] = sg / sw
        out[2] = sb / sw
    }

    /**
     * Màu da trung bình quanh điểm (x, y): 16 điểm của [TAPS] ở [rho] điểm ảnh, trọng số = bình phương mặt nạ da tại điểm đó
     * (nguồn ở (u, v) + độ lệch; mép mặt nạ lẫn tóc, áo nên góp rất ít) * exp(-|tap - c|^2 / sigma2); điểm giữa có trọng số 1. Kết quả ở out[0..2].
     */
    private fun skinTone(
        buf: FloatArray, w: Int, h: Int, x: Int, y: Int, u: Float, v: Float, rho: Float, masks: SkinMasks,
        cr: Float, cg: Float, cb: Float, tap: FloatArray, out: FloatArray,
    ) {
        var sr = cr
        var sg = cg
        var sb = cb
        var sw = 1f
        for (t in TAPS) {
            val ox = t[0] * rho
            val oy = t[1] * rho
            val m = samplePlane(masks, masks.skin, u + ox / w, v + oy / h)
            if (m <= 0f) continue
            sample(buf, w, h, x + ox, y + oy, tap)
            val dr = tap[0] - cr
            val dg = tap[1] - cg
            val db = tap[2] - cb
            val wt = m * m * exp(-(dr * dr + dg * dg + db * db) / EVEN_SIGMA2)
            sr += wt * tap[0]; sg += wt * tap[1]; sb += wt * tap[2]
            sw += wt
        }
        out[0] = sr / sw
        out[1] = sg / sw
        out[2] = sb / sw
    }

    private fun to8(v: Float): Int = (v.coerceIn(0f, 1f) * 255f).roundToInt()

    /** Bilinear sample of a planar RGB float buffer at index coordinates (fx, fy), clamped. */
    private fun sample(buf: FloatArray, w: Int, h: Int, fx: Float, fy: Float, out: FloatArray) {
        val x = fx.coerceIn(0f, (w - 1).toFloat())
        val y = fy.coerceIn(0f, (h - 1).toFloat())
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        val x1 = min(x0 + 1, w - 1)
        val y1 = min(y0 + 1, h - 1)
        val tx = x - x0
        val ty = y - y0
        for (c in 0 until 3) {
            val a = buf[3 * (y0 * w + x0) + c]
            val b = buf[3 * (y0 * w + x1) + c]
            val cc = buf[3 * (y1 * w + x0) + c]
            val dd = buf[3 * (y1 * w + x1) + c]
            out[c] = (a + (b - a) * tx) * (1f - ty) + (cc + (dd - cc) * tx) * ty
        }
    }

    /**
     * Catmull-Rom sample (4 x 4 taps, a = -0.5) of a planar RGB float buffer at index coordinates (fx, fy); position and taps
     * clamped to the image, result clamped to 0..1 (the overshoot next to hard edges). A whole-pixel position returns
     * that pixel exactly.
     */
    internal fun sampleCubic(buf: FloatArray, w: Int, h: Int, fx: Float, fy: Float, out: FloatArray) {
        val x = fx.coerceIn(0f, (w - 1).toFloat())
        val y = fy.coerceIn(0f, (h - 1).toFloat())
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        val tx = x - x0
        val ty = y - y0
        var r = 0f
        var g = 0f
        var b = 0f
        for (j in 0 until 4) {
            val wy = cubicWeight(j, ty)
            if (wy == 0f) continue
            val row = (y0 - 1 + j).coerceIn(0, h - 1) * w
            for (i in 0 until 4) {
                val k = cubicWeight(i, tx) * wy
                if (k == 0f) continue
                val o = 3 * (row + (x0 - 1 + i).coerceIn(0, w - 1))
                r += k * buf[o]
                g += k * buf[o + 1]
                b += k * buf[o + 2]
            }
        }
        out[0] = r.coerceIn(0f, 1f)
        out[1] = g.coerceIn(0f, 1f)
        out[2] = b.coerceIn(0f, 1f)
    }

    /** Catmull-Rom weight of tap [i] (0..3 = positions -1..2) at fraction [t]. */
    private fun cubicWeight(i: Int, t: Float): Float = when (i) {
        0 -> ((-0.5f * t + 1f) * t - 0.5f) * t
        1 -> (1.5f * t - 2.5f) * t * t + 1f
        2 -> ((-1.5f * t + 2f) * t + 0.5f) * t
        else -> (0.5f * t - 0.5f) * t * t
    }

    /** A 0..255 mask plane of [m] (skin, face weight, person) as 0..1: bilinear lookup at normalized (u, v). */
    private fun samplePlane(m: SkinMasks, plane: ByteArray, u: Float, v: Float): Float = samplePlane(plane, m.w, m.h, u, v)

    /** Bilinear lookup of a [mw] x [mh] 0..255 plane at normalized (u, v): grid u * mw - 0.5, clamped. */
    internal fun samplePlane(plane: ByteArray, mw: Int, mh: Int, u: Float, v: Float): Float {
        val x = (u * mw - 0.5f).coerceIn(0f, (mw - 1).toFloat())
        val y = (v * mh - 0.5f).coerceIn(0f, (mh - 1).toFloat())
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        val x1 = min(x0 + 1, mw - 1)
        val y1 = min(y0 + 1, mh - 1)
        val tx = x - x0
        val ty = y - y0
        fun at(xx: Int, yy: Int) = (plane[yy * mw + xx].toInt() and 0xFF) / 255f
        val top = at(x0, y0) + (at(x1, y0) - at(x0, y0)) * tx
        val bot = at(x0, y1) + (at(x1, y1) - at(x0, y1)) * tx
        return top + (bot - top) * ty
    }

    /** F: nearest lookup (floor(u * mw), clamped). */
    private fun sampleFaceId(m: SkinMasks, u: Float, v: Float): Int {
        val x = max(0, min(m.w - 1, floor(u * m.w).toInt()))
        val y = max(0, min(m.h - 1, floor(v * m.h).toInt()))
        return m.faceId[y * m.w + x].toInt() and 0xFF
    }
}
