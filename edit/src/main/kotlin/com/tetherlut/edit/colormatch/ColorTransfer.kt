package com.tetherlut.edit.colormatch

import com.tetherlut.edit.lut.CubeLut
import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.sqrt

/** Trung bình và độ lệch chuẩn của ba kênh Lab (L, a, b). */
class LabStats(val mean: FloatArray, val std: FloatArray)

/** Bắt chước màu kiểu Reinhard trong Lab: lấy thống kê hai ảnh rồi nướng thành LUT 3D. */
object ColorTransfer {
    const val GROUP_NAME = "Từ ảnh mẫu"

    private const val L_MIN = 3f
    private const val L_MAX = 97f
    private const val K_MIN = 0.5f
    private const val K_MAX = 2.0f
    private const val MIN_SIGMA = 1e-3f

    private const val XN = 0.95047f
    private const val YN = 1.0f
    private const val ZN = 1.08883f
    private const val EPS = 216f / 24389f
    private const val KAPPA = 24389f / 27f

    /** Thống kê Lab của các điểm có L trong [3, 97]; không có điểm nào → mean (50,0,0), std (1,1,1). */
    fun stats(argb: IntArray): LabStats {
        val lab = FloatArray(3)
        var n = 0
        val sum = DoubleArray(3)
        val sumSq = DoubleArray(3)
        for (px in argb) {
            srgbToLab(((px shr 16) and 0xFF) / 255f, ((px shr 8) and 0xFF) / 255f, (px and 0xFF) / 255f, lab)
            if (lab[0] < L_MIN || lab[0] > L_MAX) continue
            n++
            for (c in 0 until 3) {
                val v = lab[c].toDouble()
                sum[c] += v
                sumSq[c] += v * v
            }
        }
        if (n == 0) return LabStats(floatArrayOf(50f, 0f, 0f), floatArrayOf(1f, 1f, 1f))
        val mean = FloatArray(3)
        val std = FloatArray(3)
        for (c in 0 until 3) {
            val m = sum[c] / n
            mean[c] = m.toFloat()
            std[c] = sqrt((sumSq[c] / n - m * m).coerceAtLeast(0.0)).toFloat()
        }
        return LabStats(mean, std)
    }

    /** Nướng phép chuyển [source] → [target] thành LUT [size]³ (R nhanh nhất), tên [title]. */
    fun bake(source: LabStats, target: LabStats, title: String, size: Int = 33): CubeLut {
        val k = FloatArray(3) { c ->
            if (source.std[c] < MIN_SIGMA) 1f else (target.std[c] / source.std[c]).coerceIn(K_MIN, K_MAX)
        }
        val data = FloatArray(size * size * size * 3)
        val lab = FloatArray(3)
        val rgb = FloatArray(3)
        val max = (size - 1).toFloat()
        var i = 0
        for (bi in 0 until size) for (gi in 0 until size) for (ri in 0 until size) {
            srgbToLab(ri / max, gi / max, bi / max, lab)
            for (c in 0 until 3) lab[c] = target.mean[c] + (lab[c] - source.mean[c]) * k[c]
            labToSrgb(lab[0], lab[1], lab[2], rgb)
            data[i++] = rgb[0].coerceIn(0f, 1f)
            data[i++] = rgb[1].coerceIn(0f, 1f)
            data[i++] = rgb[2].coerceIn(0f, 1f)
        }
        return CubeLut(size, data, floatArrayOf(0f, 0f, 0f), floatArrayOf(1f, 1f, 1f), title)
    }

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
