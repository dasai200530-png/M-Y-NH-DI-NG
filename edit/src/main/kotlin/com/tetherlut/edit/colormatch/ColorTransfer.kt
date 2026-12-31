package com.tetherlut.edit.colormatch

import kotlin.math.cbrt
import kotlin.math.pow

/** Đổi qua lại giữa sRGB và CIE Lab. */
object ColorTransfer {
    private const val XN = 0.95047f
    private const val YN = 1.0f
    private const val ZN = 1.08883f
    private const val EPS = 216f / 24389f
    private const val KAPPA = 24389f / 27f

    /** sRGB 0..1 → CIE Lab (D65) vào [out] = (L, a, b). */
    fun srgbToLab(r: Float, g: Float, b: Float, out: FloatArray) {
        val lr = toLinear(r)
        val lg = toLinear(g)
        val lb = toLinear(b)
        val x = (0.4124564f * lr + 0.3575761f * lg + 0.1804375f * lb) / XN
        val y = (0.2126729f * lr + 0.7151522f * lg + 0.0721750f * lb) / YN
        val z = (0.0193339f * lr + 0.1191920f * lg + 0.9503041f * lb) / ZN
        val fx = labF(x)
        val fy = labF(y)
        val fz = labF(z)
        out[0] = 116f * fy - 16f
        out[1] = 500f * (fx - fy)
        out[2] = 200f * (fy - fz)
    }

    /** CIE Lab (D65) → sRGB vào [out] (không kẹp: có thể ra ngoài 0..1). */
    fun labToSrgb(l: Float, a: Float, b: Float, out: FloatArray) {
        val fy = (l + 16f) / 116f
        val fx = fy + a / 500f
        val fz = fy - b / 200f
        val x = labFInv(fx, l, false) * XN
        val y = labFInv(fy, l, true) * YN
        val z = labFInv(fz, l, false) * ZN
        val lr = 3.2404542f * x - 1.5371385f * y - 0.4985314f * z
        val lg = -0.9692660f * x + 1.8760108f * y + 0.0415560f * z
        val lb = 0.0556434f * x - 0.2040259f * y + 1.0572252f * z
        out[0] = fromLinear(lr)
        out[1] = fromLinear(lg)
        out[2] = fromLinear(lb)
    }

    private fun toLinear(c: Float): Float = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)

    private fun fromLinear(c: Float): Float =
        if (c <= 0.0031308f) 12.92f * c else 1.055f * c.coerceAtLeast(0f).pow(1f / 2.4f) - 0.055f

    private fun labF(t: Float): Float = if (t > EPS) cbrt(t) else (KAPPA * t + 16f) / 116f

    /** Hàm ngược của [labF]; với Y dùng L để chọn nhánh (chính xác hơn ở vùng tối). */
    private fun labFInv(f: Float, l: Float, isY: Boolean): Float {
        if (isY) return if (l > 8f) f * f * f else l / KAPPA
        val f3 = f * f * f
        return if (f3 > EPS) f3 else (116f * f - 16f) / KAPPA
    }
}
