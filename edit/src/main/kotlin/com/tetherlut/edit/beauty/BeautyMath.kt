package com.tetherlut.edit.beauty

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * CPU reference of the beauty pass (formulas 1, 3, 4); the GPU shader must match it.
 *
 * Pixel convention: pixel i covers [i, i+1), its centre is at continuous coordinate i + 0.5, i.e. at index
 * coordinate i. Continuous coordinate q maps to index coordinate q - 0.5. Bilinear sampling works in index
 * coordinates, clamped to [0, W-1] x [0, H-1]. Mask planes are 0..255 bytes read bilinear (mask grid index
 * u * mw - 0.5, clamped) except the face id, read nearest (floor(u * mw), clamped).
 * - Warp: d(p) = person(p) * sum of the ops at the pixel centre p = (x + 0.5, y + 0.5); person is read at
 *   u = (x + 0.5) / W (1 without masks).
 * - Skin steps: M, F and the face weight are read at the SOURCE position of the pixel, u = (x + d.x + 0.5) / W,
 *   so warped background never takes the skin mask of the face it replaced. Smoothing taps sample the warped
 *   image (kept as a float buffer) around the output pixel. smooth / whiten = all + (face[F-1] - all) * weight.
 * Output is 8-bit, rounded.
 */
object BeautyMath {
    private const val SIGMA2 = 2f * 0.08f * 0.08f
    private const val SMOOTH_MAX = 0.85f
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
        val disp = if (ops.isEmpty()) null else FloatArray(2 * n)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val o = 3 * (y * w + x)
                if (disp == null) {
                    buf[o] = planar[o]; buf[o + 1] = planar[o + 1]; buf[o + 2] = planar[o + 2]
                    continue
                }
                val person = if (masks == null) 1f else samplePlane(masks, masks.person, (x + 0.5f) / w, (y + 0.5f) / h)
                WarpField.displacement(x + 0.5f, y + 0.5f, ops, d, person)
                disp[2 * (y * w + x)] = d[0]
                disp[2 * (y * w + x) + 1] = d[1]
                // q = p + d (continuous); index coordinate = q - 0.5 = x + d.
                sample(planar, w, h, x + d[0], y + d[1], tmp)
                buf[o] = tmp[0]; buf[o + 1] = tmp[1]; buf[o + 2] = tmp[2]
            }
        }
        val doSkin = masks != null &&
            (plan.smoothAll != 0f || plan.whitenAll != 0f || plan.smoothFace.any { it != 0f } || plan.whitenFace.any { it != 0f })
        val out = IntArray(n)
        val rho = plan.radiusPx(w, h)
        val tap = FloatArray(3)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val o = 3 * (y * w + x)
                var r = buf[o]
                var g = buf[o + 1]
                var b = buf[o + 2]
                if (doSkin && masks != null) {
                    // Masks belong to the source pixel shown here: q = p + d(p).
                    val dx = disp?.get(2 * (y * w + x)) ?: 0f
                    val dy = disp?.get(2 * (y * w + x) + 1) ?: 0f
                    val u = (x + dx + 0.5f) / w
                    val v = (y + dy + 0.5f) / h
                    val m = samplePlane(masks, masks.skin, u, v)
                    if (m > 0f) {
                        val id = sampleFaceId(masks, u, v)
                        var smooth = plan.smoothAll
                        var whiten = plan.whitenAll
                        if (id >= 1) {
                            // Feathered per-face value: all + (face - all) * weight (a face without a value: all).
                            val fw = samplePlane(masks, masks.faceWeight, u, v)
                            if (id - 1 < plan.smoothFace.size) {
                                smooth = plan.smoothAll + (plan.smoothFace[id - 1] - plan.smoothAll) * fw
                            }
                            if (id - 1 < plan.whitenFace.size) {
                                whiten = plan.whitenAll + (plan.whitenFace[id - 1] - plan.whitenAll) * fw
                            }
                        }
                        if (smooth != 0f) {
                            var sr = r
                            var sg = g
                            var sb = b
                            var sw = 1f
                            for (t in TAPS) {
                                sample(buf, w, h, x + t[0] * rho, y + t[1] * rho, tap)
                                val dr = tap[0] - r
                                val dg = tap[1] - g
                                val db = tap[2] - b
                                val wt = exp(-(dr * dr + dg * dg + db * db) / SIGMA2)
                                sr += wt * tap[0]; sg += wt * tap[1]; sb += wt * tap[2]
                                sw += wt
                            }
                            val k = SMOOTH_MAX * smooth / 100f * m
                            r += (sr / sw - r) * k
                            g += (sg / sw - g) * k
                            b += (sb / sw - b) * k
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
                out[y * w + x] = (0xFF shl 24) or (to8(r) shl 16) or (to8(g) shl 8) or to8(b)
            }
        }
        return out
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

    /** A 0..255 mask plane of [m] (skin, face weight, person) as 0..1: bilinear lookup at normalized (u, v). */
    private fun samplePlane(m: SkinMasks, plane: ByteArray, u: Float, v: Float): Float {
        val x = (u * m.w - 0.5f).coerceIn(0f, (m.w - 1).toFloat())
        val y = (v * m.h - 0.5f).coerceIn(0f, (m.h - 1).toFloat())
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        val x1 = min(x0 + 1, m.w - 1)
        val y1 = min(y0 + 1, m.h - 1)
        val tx = x - x0
        val ty = y - y0
        fun at(xx: Int, yy: Int) = (plane[yy * m.w + xx].toInt() and 0xFF) / 255f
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
