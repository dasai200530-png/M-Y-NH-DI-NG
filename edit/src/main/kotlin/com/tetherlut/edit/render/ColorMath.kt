package com.tetherlut.edit.render

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.lut.CubeLut
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * CPU reference of the color pipeline (color-formulas.md, steps 1..9). The GPU shader must match this exactly.
 * Each step is a small private function so the GLSL port can mirror it line by line.
 */
object ColorMath {
    fun render(src: IntArray, width: Int, height: Int, p: EditParams, lut: CubeLut?): IntArray {
        require(src.size >= width * height) { "src too small" }
        val out = IntArray(width * height)
        val nr = p[Adjust.NOISE_REDUCTION] / 100f
        val sharpGain = 1f + p[Adjust.SHARPNESS] / 100f * 1.5f
        val expMul = 2f.pow(p[Adjust.EXPOSURE] / 50f)
        val temp = p[Adjust.TEMPERATURE] / 100f
        val tint = p[Adjust.TINT] / 100f
        val contrast = p[Adjust.CONTRAST] / 100f
        val shadows = p[Adjust.SHADOWS] / 100f
        val highlights = p[Adjust.HIGHLIGHTS] / 100f
        val saturation = p[Adjust.SATURATION] / 100f
        val vibrance = p[Adjust.VIBRANCE] / 100f
        val lutStrength = p[Adjust.LUT_STRENGTH] / 100f
        val hsl = HslMath.values(p)

        val c = FloatArray(3)
        val blur = FloatArray(3)
        val lutOut = FloatArray(3)
        for (y in 0 until height) {
            for (x in 0 until width) {
                neighborhood(src, width, height, x, y, c, blur)
                detail(c, blur, nr, sharpGain)
                exposureWhiteBalance(c, expMul, temp, tint)
                contrast(c, contrast)
                shadowsHighlights(c, shadows, highlights)
                saturation(c, saturation)
                vibrance(c, vibrance)
                clamp01(c)
                if (hsl.active) {
                    HslMath.apply(c, hsl)
                    clamp01(c)
                }
                if (lut != null) applyLut(c, lut, lutStrength, lutOut)
                out[y * width + x] = pack(c)
            }
        }
        return out
    }

    private fun luma(r: Float, g: Float, b: Float): Float = 0.2126f * r + 0.7152f * g + 0.0722f * b

    private fun smoothstep(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun srgbToLinear(v: Float): Float =
        if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).toDouble().pow(2.4).toFloat()

    private fun linearToSrgb(v: Float): Float =
        if (v <= 0.0031308f) v * 12.92f else (1.055 * v.toDouble().pow(1.0 / 2.4) - 0.055).toFloat()

    /** Step 1a: center pixel into [c], 3x3 mean (edge-clamped) into [blur]. */
    private fun neighborhood(src: IntArray, w: Int, h: Int, x: Int, y: Int, c: FloatArray, blur: FloatArray) {
        var sr = 0f
        var sg = 0f
        var sb = 0f
        for (dy in -1..1) {
            val yy = (y + dy).coerceIn(0, h - 1)
            for (dx in -1..1) {
                val xx = (x + dx).coerceIn(0, w - 1)
                val p = src[yy * w + xx]
                sr += ((p shr 16) and 0xFF) / 255f
                sg += ((p shr 8) and 0xFF) / 255f
                sb += (p and 0xFF) / 255f
            }
        }
        blur[0] = sr / 9f
        blur[1] = sg / 9f
        blur[2] = sb / 9f
        val p = src[y * w + x]
        c[0] = ((p shr 16) and 0xFF) / 255f
        c[1] = ((p shr 8) and 0xFF) / 255f
        c[2] = (p and 0xFF) / 255f
    }

    /** Step 1b: noise gate and sharpening on the detail layer d = c - blur. */
    private fun detail(c: FloatArray, blur: FloatArray, nr: Float, sharpGain: Float) {
        var dr = c[0] - blur[0]
        var dg = c[1] - blur[1]
        var db = c[2] - blur[2]
        if (nr > 0f) {
            val k = smoothstep(0f, nr * 0.08f, abs(luma(dr, dg, db)))
            dr *= k
            dg *= k
            db *= k
        }
        dr *= sharpGain
        dg *= sharpGain
        db *= sharpGain
        c[0] = blur[0] + dr
        c[1] = blur[1] + dg
        c[2] = blur[2] + db
    }

    /** Step 2. */
    private fun exposureWhiteBalance(c: FloatArray, expMul: Float, t: Float, m: Float) {
        var r = srgbToLinear(c[0]) * expMul
        var g = srgbToLinear(c[1]) * expMul
        var b = srgbToLinear(c[2]) * expMul
        r *= 1f + 0.1f * t
        b *= 1f - 0.1f * t
        g *= 1f - 0.1f * m
        c[0] = linearToSrgb(max(r, 0f))
        c[1] = linearToSrgb(max(g, 0f))
        c[2] = linearToSrgb(max(b, 0f))
    }

    /** Step 3. */
    private fun contrast(c: FloatArray, k: Float) {
        for (i in 0 until 3) c[i] = (c[i] - 0.5f) * (1f + k) + 0.5f
    }

    /** Step 4. */
    private fun shadowsHighlights(c: FloatArray, shadows: Float, highlights: Float) {
        val l = luma(c[0], c[1], c[2])
        val add = shadows * 0.25f * (1f - smoothstep(0f, 0.5f, l)) + highlights * 0.25f * smoothstep(0.5f, 1f, l)
        for (i in 0 until 3) c[i] += add
    }

    /** Step 5. */
    private fun saturation(c: FloatArray, s: Float) {
        val g = luma(c[0], c[1], c[2])
        for (i in 0 until 3) c[i] = g + (c[i] - g) * (1f + s)
    }

    /** Step 6. */
    private fun vibrance(c: FloatArray, v: Float) {
        val s = max(c[0], max(c[1], c[2])) - min(c[0], min(c[1], c[2]))
        val g = luma(c[0], c[1], c[2])
        for (i in 0 until 3) c[i] = g + (c[i] - g) * (1f + v * (1f - s))
    }

    /** Step 7. */
    private fun clamp01(c: FloatArray) {
        for (i in 0 until 3) c[i] = c[i].coerceIn(0f, 1f)
    }

    /** Step 8: CubeLut.sample does the domain normalization + trilinear lookup. */
    private fun applyLut(c: FloatArray, lut: CubeLut, strength: Float, tmp: FloatArray) {
        lut.sample(c[0], c[1], c[2], tmp)
        for (i in 0 until 3) c[i] = (c[i] + (tmp[i] - c[i]) * strength).coerceIn(0f, 1f)
    }

    /** Step 9. */
    private fun pack(c: FloatArray): Int {
        val r = (c[0] * 255f + 0.5f).toInt()
        val g = (c[1] * 255f + 0.5f).toInt()
        val b = (c[2] * 255f + 0.5f).toInt()
        return (255 shl 24) or (r shl 16) or (g shl 8) or b
    }
}
