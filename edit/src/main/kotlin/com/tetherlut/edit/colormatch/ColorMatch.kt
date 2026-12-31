package com.tetherlut.edit.colormatch

import com.tetherlut.edit.lut.CubeLut
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Lấy màu của ảnh mẫu cho ảnh đang sửa. Chỉ so trung bình màu của hai ảnh thì cảnh trong ảnh mẫu lẫn vào kết quả: mẫu chụp
 * rừng thì mặt người ngả lục. Ở đây tách ba thứ người chỉnh màu thật sự đặt lên ảnh rồi mới chuyển từng thứ:
 *
 * 1. Đường sáng tối: khớp phân bố độ sáng, chặn độ dốc để không bệt và không gãy bậc.
 * 2. Ám màu theo độ sáng: đo trên các điểm nhạt màu nhất của vùng tối, vùng giữa, vùng sáng (tường, đường, áo trắng, mây),
 *    là chỗ thấy rõ người ta đã phủ màu gì.
 * 3. Sắc và độ đậm của từng dải màu: chỉ khớp dải nào cả hai ảnh đều có (trời với trời, lá với lá, da với da).
 *
 * Màu da đổi ít nhất, để người không bị nhuộm.
 */
object ColorMatch {
    const val GROUP_NAME = "Từ ảnh mẫu"

    private const val QUANTS = 21
    private const val ZONES = 5
    private const val ZONE_WIDTH = 100f / ZONES

    /** Phần điểm nhạt màu nhất của mỗi vùng sáng dùng để đo ám màu. */
    private const val PALE = 0.15f

    private const val TONE_MIX = 0.35f
    private const val CAST_MIX = 0.85f
    private const val TURN_MIX = 0.5f
    private const val SAT_MIX = 0.2f
    private const val SLOPE_MIN = 0.5f
    private const val SLOPE_MAX = 1.7f
    private const val CAST_MAX = 20f

    /** Tâm các dải màu theo góc sắc Lab: hồng, đỏ, da và cam, vàng, lục, lơ, lam, tím. */
    private val CENTERS = floatArrayOf(5f, 30f, 55f, 90f, 130f, 195f, 265f, 315f)
    private const val SKIN = 2
    private const val BAND_WIDTH = 24f

    /** Dải màu phải chiếm chừng này số điểm ở cả hai ảnh thì mới tin hẳn. */
    private const val ENOUGH = 0.03f

    /** Những gì đo được từ một ảnh. */
    class Profile internal constructor(
        /** Độ sáng L ở các phân vị cách đều, kể cả hai đầu. */
        internal val tones: FloatArray,
        /** a, b của ám màu ở từng vùng sáng. */
        internal val cast: Array<FloatArray>,
        internal val mass: FloatArray,
        internal val hue: FloatArray,
        internal val chroma: FloatArray,
        internal val overall: Float,
    )

    fun profile(argb: IntArray): Profile {
        val n = argb.size
        val l = FloatArray(n)
        val a = FloatArray(n)
        val b = FloatArray(n)
        val lab = FloatArray(3)
        for (i in 0 until n) {
            val p = argb[i]
            ColorTransfer.srgbToLab(((p shr 16) and 0xFF) / 255f, ((p shr 8) and 0xFF) / 255f, (p and 0xFF) / 255f, lab)
            l[i] = lab[0].coerceIn(0f, 100f)
            a[i] = lab[1]
            b[i] = lab[2]
        }
        if (n == 0) {
            return Profile(
                FloatArray(QUANTS) { 100f * it / (QUANTS - 1) }, Array(ZONES) { FloatArray(2) },
                FloatArray(CENTERS.size), CENTERS.copyOf(), FloatArray(CENTERS.size), 0f,
            )
        }
        val sorted = l.copyOf().also { it.sort() }
        // Bỏ nửa phần trăm ở mỗi đầu: vài điểm cháy hay điểm nhiễu không quyết định đường sáng tối.
        val tones = FloatArray(QUANTS) { q -> sorted[((0.005f + 0.99f * q / (QUANTS - 1)) * (n - 1)).toInt()] }
        val cast = casts(l, a, b)

        val mass = FloatArray(CENTERS.size)
        val sumX = DoubleArray(CENTERS.size)
        val sumY = DoubleArray(CENTERS.size)
        val sumC = DoubleArray(CENTERS.size)
        var all = 0.0
        val c = FloatArray(2)
        for (i in 0 until n) {
            castAt(cast, l[i], c)
            val x = a[i] - c[0]
            val y = b[i] - c[1]
            val chroma = hypot(x, y)
            all += chroma
            if (chroma < 5f || l[i] < 8f || l[i] > 97f) continue
            val h = degrees(x, y)
            for (k in CENTERS.indices) {
                val w = near(h, k)
                if (w < 0.05f) continue
                mass[k] += w
                sumX[k] += w * cos(h * RAD).toDouble()
                sumY[k] += w * sin(h * RAD).toDouble()
                sumC[k] += (w * chroma).toDouble()
            }
        }
        val hue = FloatArray(CENTERS.size) { if (mass[it] == 0f) CENTERS[it] else degrees(sumX[it].toFloat(), sumY[it].toFloat()) }
        val chroma = FloatArray(CENTERS.size) { if (mass[it] == 0f) 0f else (sumC[it] / mass[it]).toFloat() }
        return Profile(tones, cast, FloatArray(CENTERS.size) { mass[it] / n }, hue, chroma, (all / n).toFloat())
    }

    private fun casts(l: FloatArray, a: FloatArray, b: FloatArray): Array<FloatArray> {
        fun zone(v: Float) = min(ZONES - 1, (v / ZONE_WIDTH).toInt())
        val bins = Array(ZONES) { IntArray(256) }
        val count = IntArray(ZONES)
        for (i in l.indices) {
            val z = zone(l[i])
            bins[z][min(255, (hypot(a[i], b[i]) * 2f).toInt())]++
            count[z]++
        }
        val limit = FloatArray(ZONES) { z ->
            var seen = 0
            var k = 0
            while (k < 255 && seen + bins[z][k] < PALE * count[z]) seen += bins[z][k++]
            (k + 1) / 2f
        }
        val sum = Array(ZONES) { DoubleArray(3) }
        for (i in l.indices) {
            val z = zone(l[i])
            if (hypot(a[i], b[i]) > limit[z]) continue
            sum[z][0] += a[i].toDouble()
            sum[z][1] += b[i].toDouble()
            sum[z][2] += 1.0
        }
        val total = sum.sumOf { it[2] }.coerceAtLeast(1.0)
        val mean = DoubleArray(2) { c -> sum.sumOf { it[c] } / total }
        // Vùng sáng nào ít điểm thì nghiêng về trung bình cả ảnh.
        val lean = 0.04 * total
        return Array(ZONES) { z ->
            val c = FloatArray(2) { ((sum[z][it] + lean * mean[it]) / (sum[z][2] + lean)).toFloat() }
            // Chỗ nhạt nhất mà vẫn đậm màu thì cả vùng là lá, là biển, không phải ám màu: bỏ dần để không nhuộm người.
            val trust = 1f - smooth((hypot(c[0], c[1]) - 12f) / 18f)
            floatArrayOf(c[0] * trust, c[1] * trust)
        }
    }

    /** Ám màu tại độ sáng [l], nội suy trơn giữa các vùng. */
    private fun castAt(cast: Array<FloatArray>, l: Float, out: FloatArray) {
        var w = 0f
        out[0] = 0f
        out[1] = 0f
        for (z in 0 until ZONES) {
            val d = (l - (z + 0.5f) * ZONE_WIDTH) / 14f
            val k = exp(-d * d / 2f) + 1e-6f
            w += k
            out[0] += k * cast[z][0]
            out[1] += k * cast[z][1]
        }
        out[0] /= w
        out[1] /= w
    }

    /** LUT [size]³ đưa màu của [source] về kiểu màu của [target]. */
    fun bake(source: Profile, target: Profile, title: String, size: Int = 33): CubeLut {
        val tone = toneCurve(source.tones, target.tones)
        val overall = if (source.overall < 1f || target.overall < 1f) 1f else (target.overall / source.overall).pow(SAT_MIX).coerceIn(0.7f, 1.3f)
        val turn = FloatArray(CENTERS.size)
        val sat = FloatArray(CENTERS.size)
        for (k in CENTERS.indices) {
            val sure = min(1f, min(source.mass[k], target.mass[k]) / ENOUGH)
            val limit = if (k == SKIN) 8f else 22f
            turn[k] = sure * TURN_MIX * (((target.hue[k] - source.hue[k]) % 360f + 540f) % 360f - 180f).coerceIn(-limit, limit)
            val own = if (source.chroma[k] < 1f) 1f else (target.chroma[k] / source.chroma[k]).pow(0.65f)
            val span = if (k == SKIN) 0.8f..1.2f else 0.7f..1.35f
            sat[k] = (overall + sure * (own - overall)).coerceIn(span)
        }
        val data = FloatArray(size * size * size * 3)
        val lab = FloatArray(3)
        val rgb = FloatArray(3)
        val from = FloatArray(2)
        val to = FloatArray(2)
        val top = (size - 1).toFloat()
        var i = 0
        for (bi in 0 until size) for (gi in 0 until size) for (ri in 0 until size) {
            ColorTransfer.srgbToLab(ri / top, gi / top, bi / top, lab)
            val l0 = lab[0].coerceIn(0f, 100f)
            val l1 = at(tone, l0)
            castAt(source.cast, l0, from)
            castAt(target.cast, l1, to)
            var x = lab[1] - from[0]
            var y = lab[2] - from[1]
            val chroma = hypot(x, y)
            val hue = degrees(x, y)
            var w = 0f
            var angle = 0f
            var gain = 0f
            for (k in CENTERS.indices) {
                val v = near(hue, k) + 1e-4f
                w += v
                angle += v * turn[k]
                gain += v * sat[k]
            }
            // Gần xám thì sắc độ không chắc: xoay ít dần, độ đậm về mức chung.
            val sure = smooth(chroma / 14f)
            angle = angle / w * sure
            gain = overall + (gain / w - overall) * sure
            val co = cos(angle * RAD)
            val si = sin(angle * RAD)
            val nx = (co * x - si * y) * gain
            y = (si * x + co * y) * gain
            x = nx
            // Hiệu ám màu, chặn mềm; đen và trắng gần như giữ nguyên, da nhận ít hơn.
            var dx = to[0] - from[0]
            var dy = to[1] - from[1]
            val d = hypot(dx, dy)
            val skin = near(degrees(lab[1], lab[2]), SKIN) * smooth(hypot(lab[1], lab[2]) / 16f)
            val k = (if (d < 1e-3f) 1f else CAST_MAX * tanh(d / CAST_MAX) / d) * CAST_MIX * smooth(l0 / 12f) * smooth((100f - l0) / 8f) * (1f - 0.45f * skin)
            dx *= k
            dy *= k
            fit(l1, from[0] + x + dx, from[1] + y + dy, rgb)
            for (c in 0..2) data[i++] = rgb[c]
        }
        return CubeLut(size, data, floatArrayOf(0f, 0f, 0f), floatArrayOf(1f, 1f, 1f), title)
    }

    /** Đường sáng tối trên các mức L 0..100 (101 số), luôn tăng, dốc trong khoảng cho phép. */
    internal fun toneCurve(source: FloatArray, target: FloatArray): FloatArray {
        val raw = FloatArray(101) { l ->
            // Phân vị của mức l trong ảnh nguồn, rồi lấy mức cùng phân vị của ảnh mẫu.
            var lo = 0
            while (lo < QUANTS - 2 && source[lo + 1] < l) lo++
            val span = source[lo + 1] - source[lo]
            val t = if (span < 1e-3f) 0.5f else ((l - source[lo]) / span).coerceIn(0f, 1f)
            val hit = target[lo] + (target[lo + 1] - target[lo]) * t
            val beyond = if (l < source[0]) l - source[0] else if (l > source[QUANTS - 1]) l - source[QUANTS - 1] else 0f
            l + TONE_MIX * (hit + beyond - l)
        }
        var slope = FloatArray(100) { (raw[it + 1] - raw[it]).coerceIn(SLOPE_MIN, SLOPE_MAX) }
        slope = FloatArray(100) { i ->
            var s = 0f
            var w = 0f
            for (j in max(0, i - 18)..min(99, i + 18)) {
                val g = exp(-(i - j) * (i - j) / 98f)
                s += g * slope[j]
                w += g
            }
            s / w
        }
        // Neo ở mức giữa của ảnh, đi ra hai phía.
        val mid = source[QUANTS / 2].toInt().coerceIn(20, 80)
        val out = FloatArray(101)
        out[mid] = raw[mid].coerceIn(12f, 88f)
        for (i in mid + 1..100) out[i] = out[i - 1] + slope[i - 1]
        for (i in mid - 1 downTo 0) out[i] = out[i + 1] - slope[i]
        // Điểm đen, điểm trắng nằm trong khoảng ảnh mẫu có: mẫu phai màu thì đen được nâng, không bao giờ cắt cụt.
        val black = (0.8f * (target[0] - source[0])).coerceIn(0f, 12f)
        val white = 100f - (0.6f * (source[QUANTS - 1] - target[QUANTS - 1])).coerceIn(0f, 10f)
        val up = (white - out[mid]) / (out[100] - out[mid])
        val down = (out[mid] - black) / (out[mid] - out[0])
        val m = out[mid]
        for (i in 0..100) {
            // Co giãn dồn về đầu, để vùng giữa giữ đúng độ tương phản vừa tính.
            val far = if (i >= mid) (i - mid) / (100f - mid) else (mid - i) / mid.toFloat()
            val k = if (i >= mid) up else down
            out[i] = m + (out[i] - m) * (1f + (k - 1f) * smooth(far))
        }
        for (i in 1..100) out[i] = max(out[i], out[i - 1] + 0.05f)
        val over = out[100]
        if (over > 100f) for (i in 0..100) out[i] = min(out[i], 100f)
        return out
    }

    private fun at(curve: FloatArray, l: Float): Float {
        val i = min(99, l.toInt())
        return curve[i] + (curve[i + 1] - curve[i]) * (l - i)
    }

    /** Màu ngoài sRGB thì nhạt bớt về độ xám cùng độ sáng, giữ sắc thay vì cắt cụt từng kênh. */
    private fun fit(l: Float, a: Float, b: Float, out: FloatArray) {
        fun ok(k: Float): Boolean {
            ColorTransfer.labToSrgb(l, a * k, b * k, out)
            return out.all { it in -0.002f..1.002f }
        }
        if (!ok(1f)) {
            var lo = 0f
            var hi = 1f
            repeat(9) {
                val m = (lo + hi) / 2f
                if (ok(m)) lo = m else hi = m
            }
            ok(lo)
        }
        for (c in 0..2) out[c] = out[c].coerceIn(0f, 1f)
    }

    private fun near(hue: Float, band: Int): Float {
        val d = abs(((hue - CENTERS[band]) % 360f + 540f) % 360f - 180f) / BAND_WIDTH
        return exp(-d * d / 2f)
    }

    private fun degrees(x: Float, y: Float) = (atan2(y, x) / RAD + 360f) % 360f

    private fun smooth(x: Float): Float {
        val t = x.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private const val RAD = (PI / 180.0).toFloat()
}
