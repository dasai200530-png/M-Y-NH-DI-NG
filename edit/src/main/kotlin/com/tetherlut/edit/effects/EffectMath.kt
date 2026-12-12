package com.tetherlut.edit.effects

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.beauty.BeautyMath
import com.tetherlut.edit.beauty.BeautyPlan
import com.tetherlut.edit.beauty.PersonMask
import com.tetherlut.edit.beauty.SkinMask
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Giá trị thanh hiệu ứng ở đơn vị thanh (0..100, −100..100, hai màu là độ 0..360), đọc từ [EditParams]. */
data class EffectSettings(
    val grain: Float,
    val vignette: Float,
    val lightLeak: Float,
    val bgBlur: Float,
    val bloom: Float,
    val halation: Float,
    val bw: Float,
    val bwTone: Float,
    val splitAmount: Float,
    val splitShadowHue: Float,
    val splitHighlightHue: Float,
) {
    /** Mọi thanh cường độ bằng 0 (tông đen trắng và hai màu tách tông chỉ là tham số phụ, không tính). */
    val isIdentity: Boolean
        get() = grain == 0f && vignette == 0f && lightLeak == 0f && bgBlur == 0f && bloom == 0f &&
            halation == 0f && bw == 0f && splitAmount == 0f

    /** Có hiệu ứng cần bản nhỏ làm mờ (xóa phông, phát sáng, viền sáng). */
    val needsLow: Boolean get() = bgBlur > 0f || bloom > 0f || halation > 0f

    companion object {
        fun from(p: EditParams) = EffectSettings(
            grain = p[Adjust.GRAIN],
            vignette = p[Adjust.VIGNETTE],
            lightLeak = p[Adjust.LIGHT_LEAK],
            bgBlur = p[Adjust.BG_BLUR],
            bloom = p[Adjust.BLOOM],
            halation = p[Adjust.HALATION],
            bw = p[Adjust.BW],
            bwTone = p[Adjust.BW_TONE],
            splitAmount = p[Adjust.SPLIT_AMOUNT],
            splitShadowHue = p[Adjust.SPLIT_SHADOW_HUE],
            splitHighlightHue = p[Adjust.SPLIT_HIGHLIGHT_HUE],
        )
    }
}

/** Bản nhỏ của ảnh đã chỉnh: [rgb] xen kẽ r,g,b trong 0..1, lưới [w] x [h]. */
class LowImage(val w: Int, val h: Int, val rgb: FloatArray)

/**
 * Các mặt phẳng làm mờ trên lưới [w] x [h] của bản nhỏ (chỉ dựng cái cần, còn lại null): [bg1]/[bg2] = nền làm mờ hai
 * mức (rgb xen kẽ), [bgWeight] = 1 − người (một kênh), [bloom] = ánh sáng lan (rgb xen kẽ), [halo] = viền sáng (một kênh).
 */
class EffectLow(
    val w: Int,
    val h: Int,
    val bg1: FloatArray?,
    val bg2: FloatArray?,
    val bgWeight: FloatArray?,
    val bloom: FloatArray?,
    val halo: FloatArray?,
)

/**
 * CPU reference of the effects stage (plan 5, "Công thức hiệu ứng"); the GPU shader must match it. [apply] works on a
 * block of the full image, only from normalized coordinates of the whole image (u, v), its long edge and the shared
 * [EffectLow] planes, so any split into blocks gives the same pixels.
 */
object EffectMath {
    const val LOW_EDGE = 512
    private const val BG_R1 = 4
    private const val BG_R2 = 12
    private const val BLOOM_R = 10
    private const val HALO_R = 3
    private const val GRAIN_CELL_EDGE = 1600f

    private fun luma(r: Float, g: Float, b: Float): Float = 0.2126f * r + 0.7152f * g + 0.0722f * b

    private fun smoothstep(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /**
     * Area average of the image down to a long edge of min([maxEdge], max(w, h)): lw = round(w k), lh = round(h k),
     * k = small long edge / max(w, h); each cell averages the pixels whose centre lies in it. [row] fills [out]
     * (size w) with the ARGB pixels of row y; rows are read one by one, in order, and never kept.
     */
    fun downscale(w: Int, h: Int, maxEdge: Int = LOW_EDGE, row: (y: Int, out: IntArray) -> Unit): LowImage {
        require(w > 0 && h > 0 && maxEdge > 0) { "bad size" }
        val long = max(w, h)
        val k = min(maxEdge, long).toDouble() / long
        val lw = max(1, (w * k).roundToInt())
        val lh = max(1, (h * k).roundToInt())
        val colOf = IntArray(w) { min(lw - 1, ((it + 0.5) * lw / w).toInt()) }
        val colCount = IntArray(lw)
        for (x in 0 until w) colCount[colOf[x]]++
        val rowCount = IntArray(lh)
        val sum = DoubleArray(lw * lh * 3)
        val line = IntArray(w)
        for (y in 0 until h) {
            row(y, line)
            val ly = min(lh - 1, ((y + 0.5) * lh / h).toInt())
            rowCount[ly]++
            val base = ly * lw
            for (x in 0 until w) {
                val p = line[x]
                val o = 3 * (base + colOf[x])
                sum[o] += ((p shr 16) and 0xFF).toDouble()
                sum[o + 1] += ((p shr 8) and 0xFF).toDouble()
                sum[o + 2] += (p and 0xFF).toDouble()
            }
        }
        val rgb = FloatArray(lw * lh * 3)
        for (ly in 0 until lh) {
            for (lx in 0 until lw) {
                val n = colCount[lx].toLong() * rowCount[ly]
                val o = 3 * (ly * lw + lx)
                for (c in 0 until 3) rgb[o + c] = if (n == 0L) 0f else (sum[o + c] / (n * 255.0)).toFloat()
            }
        }
        return LowImage(lw, lh, rgb)
    }

    /**
     * Blur planes needed by [s]. [person] (0..1 per cell of the low grid, see [personLow]) null = no person mask:
     * the background blur is skipped (no bg planes). bg2 is only built when the slider is above 50.
     */
    fun buildLow(img: LowImage, s: EffectSettings, person: FloatArray?): EffectLow {
        val lw = img.w
        val lh = img.h
        val n = lw * lh
        val rgb = img.rgb
        var bg1: FloatArray? = null
        var bg2: FloatArray? = null
        var bgWeight: FloatArray? = null
        if (s.bgBlur > 0f && person != null) {
            require(person.size == n) { "person size mismatch" }
            val b = FloatArray(n) { 1f - person[it].coerceIn(0f, 1f) }
            val lb = FloatArray(3 * n) { rgb[it] * b[it / 3] }
            fun level(r: Int): FloatArray {
                val num = boxBlur3(lb, lw, lh, 3, r)
                val den = boxBlur3(b, lw, lh, 1, r)
                return FloatArray(3 * n) { i ->
                    val d = den[i / 3]
                    if (d < 1e-3f) rgb[i] else num[i] / max(d, 1e-4f)
                }
            }
            bg1 = level(BG_R1)
            if (s.bgBlur / 100f > 0.5f) bg2 = level(BG_R2)
            bgWeight = b
        }
        var bloom: FloatArray? = null
        if (s.bloom > 0f) {
            val src = FloatArray(3 * n) { i ->
                val p = i / 3
                rgb[i] * smoothstep(0.65f, 1f, luma(rgb[3 * p], rgb[3 * p + 1], rgb[3 * p + 2]))
            }
            bloom = boxBlur3(src, lw, lh, 3, BLOOM_R)
        }
        var halo: FloatArray? = null
        if (s.halation > 0f) {
            val src = FloatArray(n) { smoothstep(0.75f, 1f, luma(rgb[3 * it], rgb[3 * it + 1], rgb[3 * it + 2])) }
            halo = boxBlur3(src, lw, lh, 1, HALO_R)
        }
        return EffectLow(lw, lh, bg1, bg2, bgWeight, bloom, halo)
    }

    /**
     * Person value (0..1) of every cell of an [lw] x [lh] grid at the SOURCE point of the beautified image shown there:
     * the inverse map of the beauty plan ([BeautyMath.sourcePoint], ops/restores/legs scaled to that grid) moves the
     * lookup point; a null or non-warping plan reads straight.
     */
    fun personLow(mask: PersonMask, lw: Int, lh: Int, plan: BeautyPlan?): FloatArray {
        val warp = plan != null && (plan.ops.isNotEmpty() || plan.legs != null)
        val ops = if (warp) plan!!.pixelOps(lw, lh) else emptyList()
        val dots = if (warp) plan!!.pixelRestores(lw, lh) else emptyList()
        val d = FloatArray(2)
        val out = FloatArray(lw * lh)
        for (y in 0 until lh) {
            for (x in 0 until lw) {
                var u = (x + 0.5f) / lw
                var v = (y + 0.5f) / lh
                if (warp) {
                    BeautyMath.sourcePoint(x + 0.5f, y + 0.5f, lw, lh, ops, plan!!.legs, dots, plan.masks, d)
                    u = (x + d[0] + 0.5f) / lw
                    v = (y + d[1] + 0.5f) / lh
                }
                out[y * lw + x] = BeautyMath.samplePlane(mask.values, mask.w, mask.h, u, v)
            }
        }
        return out
    }

    /**
     * Steps 1-9 on the block [px] (w x h, ARGB) whose top-left pixel is (originX, originY) of the fullW x fullH
     * image. [low] null skips steps 1-3. Output is opaque.
     */
    fun apply(
        px: IntArray, w: Int, h: Int, originX: Int, originY: Int, fullW: Int, fullH: Int,
        s: EffectSettings, low: EffectLow?,
    ): IntArray {
        require(px.size >= w * h) { "px too small" }
        if (s.isIdentity) return px.copyOf(w * h)
        val sBg = s.bgBlur / 100f
        val sBloom = s.bloom / 100f
        val sHalo = s.halation / 100f
        val sBw = s.bw / 100f
        val tone = s.bwTone / 100f
        val split = s.splitAmount / 100f
        val sLeak = s.lightLeak / 100f
        val sVig = s.vignette / 100f
        val sGrain = s.grain / 100f
        val bg1 = low?.bg1
        val bgW = low?.bgWeight
        val bg2 = low?.bg2 ?: bg1
        val bloomPlane = low?.bloom
        val haloPlane = low?.halo
        val doBg = low != null && bg1 != null && bgW != null && sBg > 0f
        val doBloom = low != null && bloomPlane != null && sBloom > 0f
        val doHalo = low != null && haloPlane != null && sHalo > 0f
        val shadowTone = hueTone(s.splitShadowHue)
        val highlightTone = hueTone(s.splitHighlightHue)
        val cell = max(1f, max(fullW, fullH) / GRAIN_CELL_EDGE)
        val out = IntArray(w * h)
        val t3 = FloatArray(3)
        val t1 = FloatArray(1)
        val t3b = FloatArray(3)
        for (y in 0 until h) {
            val fy = originY + y
            val v = (fy + 0.5f) / fullH
            for (x in 0 until w) {
                val fx = originX + x
                val u = (fx + 0.5f) / fullW
                val p = px[y * w + x]
                var r = ((p shr 16) and 0xFF) / 255f
                var g = ((p shr 8) and 0xFF) / 255f
                var b = (p and 0xFF) / 255f
                if (doBg) {
                    // 1. Background blur: B = s <= 0.5 ? B1 : mix(B1, B2, 2s - 1); c = mix(c, B, b min(1, 2s)).
                    sampleLow(bgW!!, 1, low!!.w, low.h, u, v, t1)
                    sampleLow(bg1!!, 3, low.w, low.h, u, v, t3)
                    if (sBg > 0.5f) {
                        sampleLow(bg2!!, 3, low.w, low.h, u, v, t3b)
                        val m = 2f * sBg - 1f
                        for (i in 0 until 3) t3[i] += (t3b[i] - t3[i]) * m
                    }
                    val k = t1[0] * min(1f, 2f * sBg)
                    r += (t3[0] - r) * k
                    g += (t3[1] - g) * k
                    b += (t3[2] - b) * k
                }
                if (doBloom) {
                    // 2. Bloom (screen blend).
                    sampleLow(bloomPlane!!, 3, low!!.w, low.h, u, v, t3)
                    r = 1f - (1f - r) * (1f - 0.9f * sBloom * t3[0])
                    g = 1f - (1f - g) * (1f - 0.9f * sBloom * t3[1])
                    b = 1f - (1f - b) * (1f - 0.9f * sBloom * t3[2])
                }
                if (doHalo) {
                    // 3. Halation: red-orange glow around bright areas, less on pixels that are already bright.
                    sampleLow(haloPlane!!, 1, low!!.w, low.h, u, v, t1)
                    val k = 0.7f * sHalo * t1[0] * (1f - smoothstep(0.75f, 1f, luma(r, g, b)))
                    r = 1f - (1f - r) * (1f - k)
                    g = 1f - (1f - g) * (1f - k * 0.32f)
                    b = 1f - (1f - b) * (1f - k * 0.12f)
                }
                if (sBw > 0f) {
                    // 4. Black and white with a warm/cool tone in the mid-tones.
                    val l = luma(r, g, b)
                    val f = tone * 0.06f * (1f - abs(2f * l - 1f))
                    r += (l + f - r) * sBw
                    g += (l - g) * sBw
                    b += (l - f - b) * sBw
                }
                if (split > 0f) {
                    // 5. Split toning.
                    val l = luma(r, g, b)
                    val wS = 1f - smoothstep(0f, 0.55f, l)
                    val wH = smoothstep(0.45f, 1f, l)
                    r += 0.12f * split * (wS * shadowTone[0] + wH * highlightTone[0])
                    g += 0.12f * split * (wS * shadowTone[1] + wH * highlightTone[1])
                    b += 0.12f * split * (wS * shadowTone[2] + wH * highlightTone[2])
                }
                if (sLeak > 0f) {
                    // 6. Light leak, a warm blob in the top-left.
                    val a = u / 0.35f
                    val c = (v - 0.25f) / 0.6f
                    val wt = exp(-(a * a + c * c))
                    r = 1f - (1f - r) * (1f - 0.85f * sLeak * wt)
                    g = 1f - (1f - g) * (1f - 0.85f * sLeak * wt * 0.5f)
                    b = 1f - (1f - b) * (1f - 0.85f * sLeak * wt * 0.18f)
                }
                if (sVig != 0f) {
                    // 7. Vignette (> 0 darkens the corners, < 0 lightens them).
                    val dx = 2f * u - 1f
                    val dy = 2f * v - 1f
                    val f = smoothstep(0.4f, 1f, sqrt((dx * dx + dy * dy) / 2f))
                    if (sVig > 0f) {
                        val m = 1f - 0.65f * sVig * f
                        r *= m
                        g *= m
                        b *= m
                    } else {
                        val m = -sVig * 0.5f * f
                        r += (1f - r) * m
                        g += (1f - g) * m
                        b += (1f - b) * m
                    }
                }
                if (sGrain > 0f) {
                    // 8. Film grain: value noise on cells of the full image, strongest in the mid-tones.
                    val l2 = 2f * luma(r, g, b) - 1f
                    val amp = 0.12f * sGrain * (0.35f + 0.65f * (1f - l2 * l2))
                    val n = valueNoise((fx + 0.5f) / cell, (fy + 0.5f) / cell) * amp
                    r += n
                    g += n
                    b += n
                }
                out[y * w + x] = (0xFF shl 24) or (to8(r) shl 16) or (to8(g) shl 8) or to8(b)
            }
        }
        return out
    }

    private fun to8(v: Float): Int = (v.coerceIn(0f, 1f) * 255f + 0.5f).toInt()

    /** hue(h) - luma(hue(h)) where hue(h) = clamp(|mod(h/60 + (0, 4, 2), 6) - 3| - 1, 0, 1). */
    private fun hueTone(h: Float): FloatArray {
        val offs = floatArrayOf(0f, 4f, 2f)
        val c = FloatArray(3) { i ->
            val x = h / 60f + offs[i]
            val m = x - 6f * floor(x / 6f)
            (abs(m - 3f) - 1f).coerceIn(0f, 1f)
        }
        val l = luma(c[0], c[1], c[2])
        return FloatArray(3) { c[it] - l }
    }

    private fun hash(ix: Int, iy: Int): Int {
        var h = ix * 0x8da6b343L.toInt() xor iy * 0xd8163841L.toInt()
        h = h xor (h ushr 13)
        h *= 0x5bd1e995
        h = h xor (h ushr 15)
        return h
    }

    private fun cornerNoise(ix: Int, iy: Int): Float = (hash(ix, iy) and 0xFFFF) / 65535f - 0.5f

    /** Bilinear (smooth-step weights) value noise at grain-grid coordinates (gx, gy), in -0.5..0.5. */
    private fun valueNoise(gx: Float, gy: Float): Float {
        val ix = floor(gx).toInt()
        val iy = floor(gy).toInt()
        val fx = gx - ix
        val fy = gy - iy
        val sx = fx * fx * (3f - 2f * fx)
        val sy = fy * fy * (3f - 2f * fy)
        val a = cornerNoise(ix, iy)
        val b = cornerNoise(ix + 1, iy)
        val c = cornerNoise(ix, iy + 1)
        val d = cornerNoise(ix + 1, iy + 1)
        val top = a + (b - a) * sx
        val bot = c + (d - c) * sx
        return top + (bot - top) * sy
    }

    /** Bilinear sample of a [ch]-channel plane of the low grid at normalized (u, v): grid u * lw - 0.5, clamped. */
    private fun sampleLow(a: FloatArray, ch: Int, lw: Int, lh: Int, u: Float, v: Float, out: FloatArray) {
        val x = (u * lw - 0.5f).coerceIn(0f, (lw - 1).toFloat())
        val y = (v * lh - 0.5f).coerceIn(0f, (lh - 1).toFloat())
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        val x1 = min(x0 + 1, lw - 1)
        val y1 = min(y0 + 1, lh - 1)
        val tx = x - x0
        val ty = y - y0
        for (c in 0 until ch) {
            val p00 = a[ch * (y0 * lw + x0) + c]
            val p10 = a[ch * (y0 * lw + x1) + c]
            val p01 = a[ch * (y1 * lw + x0) + c]
            val p11 = a[ch * (y1 * lw + x1) + c]
            out[c] = (p00 + (p10 - p00) * tx) * (1f - ty) + (p01 + (p11 - p01) * tx) * ty
        }
    }

    /** Box blur of radius [r] cells, 3 passes, separable, edges clamped, [ch] interleaved channels; returns a new array. */
    private fun boxBlur3(src: FloatArray, w: Int, h: Int, ch: Int, r: Int): FloatArray {
        val a = src.copyOf()
        val line = FloatArray(max(w, h))
        val res = FloatArray(max(w, h))
        val n = 2 * r + 1
        repeat(3) {
            for (c in 0 until ch) {
                for (y in 0 until h) {
                    for (x in 0 until w) line[x] = a[ch * (y * w + x) + c]
                    SkinMask.blurLine(line, res, w, r, n)
                    for (x in 0 until w) a[ch * (y * w + x) + c] = res[x]
                }
                for (x in 0 until w) {
                    for (y in 0 until h) line[y] = a[ch * (y * w + x) + c]
                    SkinMask.blurLine(line, res, h, r, n)
                    for (y in 0 until h) a[ch * (y * w + x) + c] = res[y]
                }
            }
        }
        return a
    }
}
