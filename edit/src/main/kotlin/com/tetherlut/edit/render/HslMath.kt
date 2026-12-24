package com.tetherlut.edit.render

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/** One HSL color band: center hue in degrees and its three sliders (as in Lightroom / VSCO "HSL"). */
enum class HslBand(val labelVi: String, val centerDeg: Float, val rgb: Int, val hue: Adjust, val sat: Adjust, val lum: Adjust) {
    RED("Đỏ", 0f, 0xFFE53935.toInt(), Adjust.HSL_RED_HUE, Adjust.HSL_RED_SAT, Adjust.HSL_RED_LUM),
    ORANGE("Cam", 30f, 0xFFFB8C00.toInt(), Adjust.HSL_ORANGE_HUE, Adjust.HSL_ORANGE_SAT, Adjust.HSL_ORANGE_LUM),
    YELLOW("Vàng", 60f, 0xFFFDD835.toInt(), Adjust.HSL_YELLOW_HUE, Adjust.HSL_YELLOW_SAT, Adjust.HSL_YELLOW_LUM),
    GREEN("Xanh lá", 120f, 0xFF43A047.toInt(), Adjust.HSL_GREEN_HUE, Adjust.HSL_GREEN_SAT, Adjust.HSL_GREEN_LUM),
    AQUA("Xanh ngọc", 180f, 0xFF00ACC1.toInt(), Adjust.HSL_AQUA_HUE, Adjust.HSL_AQUA_SAT, Adjust.HSL_AQUA_LUM),
    BLUE("Xanh dương", 240f, 0xFF1E88E5.toInt(), Adjust.HSL_BLUE_HUE, Adjust.HSL_BLUE_SAT, Adjust.HSL_BLUE_LUM),
    PURPLE("Tím", 270f, 0xFF8E24AA.toInt(), Adjust.HSL_PURPLE_HUE, Adjust.HSL_PURPLE_SAT, Adjust.HSL_PURPLE_LUM),
    MAGENTA("Hồng", 300f, 0xFFD81B60.toInt(), Adjust.HSL_MAGENTA_HUE, Adjust.HSL_MAGENTA_SAT, Adjust.HSL_MAGENTA_LUM),
    ;

    val adjusts: List<Adjust> get() = listOf(hue, sat, lum)
}

/**
 * Step 7b of the color pipeline (after the first clamp): per-band hue shift, saturation and luminance.
 * Bands blend with a raised cosine between neighbouring centers, so the weights always sum to 1 and an edit
 * never makes a hard edge. Near-grey pixels are left alone (their hue is noise). The GLSL port is in ColorShader.
 */
object HslMath {
    /** Largest hue shift at ±100, in degrees. */
    const val MAX_SHIFT_DEG = 30f

    /** Luminance gain at ±100 (×1.5 or ×0.5 for a fully saturated color). */
    const val LUM_GAIN = 0.5f

    /** Chroma below which a pixel counts as grey; full effect from [CHROMA_FULL]. */
    const val CHROMA_FULL = 0.15f

    private val CENTERS = HslBand.entries.map { it.centerDeg }.toFloatArray()

    class Values(val hue: FloatArray, val sat: FloatArray, val lum: FloatArray) {
        val active: Boolean = (hue + sat + lum).any { it != 0f }
    }

    /** Slider values / 100, in band order. */
    fun values(p: EditParams): Values = Values(
        FloatArray(HslBand.entries.size) { p[HslBand.entries[it].hue] / 100f },
        FloatArray(HslBand.entries.size) { p[HslBand.entries[it].sat] / 100f },
        FloatArray(HslBand.entries.size) { p[HslBand.entries[it].lum] / 100f },
    )

    /** Hue in degrees [0, 360) of an RGB triple with max [mx] and chroma [ch] > 0. */
    fun hueDeg(r: Float, g: Float, b: Float, mx: Float, ch: Float): Float {
        val h = when (mx) {
            r -> {
                val x = (g - b) / ch
                x - 6f * kotlin.math.floor(x / 6f)
            }
            g -> (b - r) / ch + 2f
            else -> (r - g) / ch + 4f
        }
        return h * 60f
    }

    /** Index of the band at or below [h] (degrees, 0..360) and the weight of that band; the next band gets 1 - w. */
    fun segment(h: Float): Pair<Int, Float> {
        var i = CENTERS.size - 1
        for (k in 0 until CENTERS.size - 1) if (h >= CENTERS[k] && h < CENTERS[k + 1]) i = k
        val c0 = CENTERS[i]
        val c1 = if (i == CENTERS.size - 1) 360f else CENTERS[i + 1]
        val t = ((h - c0) / (c1 - c0)).coerceIn(0f, 1f)
        val wl = 0.5f + 0.5f * cos(PI.toFloat() * t)
        return i to wl
    }

    fun apply(c: FloatArray, v: Values) {
        val mx = max(c[0], max(c[1], c[2]))
        val mn = min(c[0], min(c[1], c[2]))
        val ch = mx - mn
        if (ch <= 1e-5f) return
        val h = hueDeg(c[0], c[1], c[2], mx, ch)
        val (i, wl) = segment(h)
        val j = (i + 1) % CENTERS.size
        val wr = 1f - wl
        val t = ((ch) / CHROMA_FULL).coerceIn(0f, 1f)
        val strength = t * t * (3f - 2f * t)
        val dh = (wl * v.hue[i] + wr * v.hue[j]) * strength
        val ds = (wl * v.sat[i] + wr * v.sat[j]) * strength
        val dl = (wl * v.lum[i] + wr * v.lum[j]) * strength

        if (dh != 0f) {
            var nh = h + dh * MAX_SHIFT_DEG
            nh -= 360f * kotlin.math.floor(nh / 360f)
            hsvChroma(nh, ch, mx, c)
        }
        val g = 0.2126f * c[0] + 0.7152f * c[1] + 0.0722f * c[2]
        val k = 1f + ds
        val m = 1f + LUM_GAIN * dl
        for (n in 0 until 3) c[n] = (g + (c[n] - g) * k) * m
    }

    /** RGB with hue [h] (degrees), chroma [ch] and max [mx] into [out]. */
    fun hsvChroma(h: Float, ch: Float, mx: Float, out: FloatArray) {
        val hp = h / 60f
        val x = ch * (1f - abs(hp - 2f * kotlin.math.floor(hp / 2f) - 1f))
        val m = mx - ch
        val r: Float
        val g: Float
        val b: Float
        when {
            hp < 1f -> { r = ch; g = x; b = 0f }
            hp < 2f -> { r = x; g = ch; b = 0f }
            hp < 3f -> { r = 0f; g = ch; b = x }
            hp < 4f -> { r = 0f; g = x; b = ch }
            hp < 5f -> { r = x; g = 0f; b = ch }
            else -> { r = ch; g = 0f; b = x }
        }
        out[0] = r + m
        out[1] = g + m
        out[2] = b + m
    }
}
