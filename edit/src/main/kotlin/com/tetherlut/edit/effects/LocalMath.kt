package com.tetherlut.edit.effects

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.serialization.Serializable

/** Hình của một vùng chỉnh cục bộ. */
@Serializable
enum class LocalKind {
    RADIAL, LINEAR, RECT, DIAMOND, BAND, DRAWN;

    /** Hình có tâm, hai bán trục và góc xoay. */
    val boxed: Boolean get() = this == RADIAL || this == RECT || this == DIAMOND
}

/**
 * Một vùng chỉnh cục bộ của một tấm ảnh, trong tọa độ chuẩn hóa 0..1 của cả ảnh (chưa cắt).
 *
 * - [LocalKind.RADIAL], [LocalKind.RECT], [LocalKind.DIAMOND]: elip, chữ nhật góc tròn, hình thoi có tâm ([ax], [ay]),
 *   bán trục [bx] theo chiều ngang và [by] theo chiều dọc (phần của cạnh ảnh), xoay [angle] độ theo chiều kim đồng hồ.
 * - [LocalKind.LINEAR]: dải chuyển từ điểm A ([ax], [ay], chỉnh đủ) tới điểm B ([bx], [by], hết chỉnh); [feather]
 *   không dùng.
 * - [LocalKind.BAND]: vệt thẳng chạy suốt ảnh, tâm vệt đi qua A, mép vệt đi qua B.
 * - [LocalKind.DRAWN]: vùng tự vẽ [strokes], dời đi một đoạn ([ax], [ay]).
 *
 * [feather] 0..1 là độ mềm của viền, [invert] = chỉnh phía ngoài vùng.
 *
 * Mục chỉnh −100..100: [exposure] phơi sáng, [contrast] tương phản, [saturation] bão hòa, [warmth] ấm/lạnh, [tint]
 * lục/hồng. [hue] −180..180 độ xoay màu đang có. [color] 0..100 phủ màu có sắc [colorHue] (0..360 độ).
 */
@Serializable
data class LocalMask(
    val kind: LocalKind,
    val ax: Float,
    val ay: Float,
    val bx: Float,
    val by: Float,
    val feather: Float = 0.5f,
    val invert: Boolean = false,
    val exposure: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val warmth: Float = 0f,
    val angle: Float = 0f,
    val tint: Float = 0f,
    val hue: Float = 0f,
    val color: Float = 0f,
    val colorHue: Float = 30f,
    val strokes: List<LocalStroke> = emptyList(),
    /** Vùng này do combo mang tới: dùng combo khác thì nó đi theo combo cũ, vùng tự thêm thì ở lại. */
    val fromCombo: Boolean = false,
) {
    /** Có mục chỉnh khác 0 (vùng không chỉnh gì hoặc chưa vẽ gì thì bỏ qua khi dựng ảnh). */
    val active: Boolean
        get() = (kind != LocalKind.DRAWN || strokes.isNotEmpty()) &&
            (exposure != 0f || contrast != 0f || saturation != 0f || warmth != 0f || tint != 0f || hue != 0f || color != 0f)

    /** Các số tính sẵn từ góc và màu, để không phải tính lại ở từng điểm ảnh. */
    internal val pre: Pre by lazy(LazyThreadSafetyMode.PUBLICATION) { Pre(this) }

    internal class Pre(m: LocalMask) {
        val cosA = cos(m.angle * LocalMath.DEG)
        val sinA = sin(m.angle * LocalMath.DEG)
        val cosH = cos(m.hue * LocalMath.DEG)
        val sinH = sin(m.hue * LocalMath.DEG)
        val tone = EffectMath.hueTone(m.colorHue)
    }

    /** Khóa so sánh cho ảnh đã dựng: mọi thứ làm đổi điểm ảnh, không kể vùng từ đâu tới. */
    val key: String
        get() = listOf(
            kind.name, ax, ay, bx, by, feather, invert, exposure, contrast, saturation, warmth, angle, tint, hue, color, colorHue,
            strokes.joinToString("/") { "${it.mode.name}:${it.r}:${it.path}" },
        ).joinToString(",")

    /** Kẹp mọi trường vào khoảng hợp lệ (đọc từ tệp hoặc kéo tay cầm ra ngoài ảnh). */
    fun clamped(): LocalMask {
        fun f(v: Float, a: Float, b: Float, bad: Float = 0f) = if (v.isNaN()) bad else v.coerceIn(a, b)
        val drawn = kind == LocalKind.DRAWN
        return copy(
            ax = if (drawn) f(ax, -1f, 1f) else f(ax, -0.5f, 1.5f, 0.5f),
            ay = if (drawn) f(ay, -1f, 1f) else f(ay, -0.5f, 1.5f, 0.5f),
            bx = if (kind.boxed) f(bx, LocalMath.MIN_RADIUS, 1.5f, 0.2f) else f(bx, -0.5f, 1.5f),
            by = if (kind.boxed) f(by, LocalMath.MIN_RADIUS, 1.5f, 0.2f) else f(by, -0.5f, 1.5f),
            feather = f(feather, 0f, 1f),
            exposure = f(exposure, -100f, 100f),
            contrast = f(contrast, -100f, 100f),
            saturation = f(saturation, -100f, 100f),
            warmth = f(warmth, -100f, 100f),
            angle = f(angle, -180f, 180f),
            tint = f(tint, -100f, 100f),
            hue = f(hue, -180f, 180f),
            color = f(color, 0f, 100f),
            colorHue = f(colorHue, 0f, 360f),
            strokes = if (strokes.size > LocalMath.MAX_STROKES) strokes.takeLast(LocalMath.MAX_STROKES) else strokes,
        )
    }

    /** Dời cả vùng một đoạn ([dx], [dy]) theo tọa độ chuẩn hóa. */
    fun moved(dx: Float, dy: Float): LocalMask =
        if (kind.boxed || kind == LocalKind.DRAWN) copy(ax = ax + dx, ay = ay + dy).clamped()
        else copy(ax = ax + dx, ay = ay + dy, bx = bx + dx, by = by + dy).clamped()

    companion object {
        /** Vùng có tâm mới giữa ảnh, cao 40% cạnh dọc, cân thật trên ảnh tỉ lệ [aspect] = rộng / cao. */
        fun newShape(kind: LocalKind, aspect: Float): LocalMask {
            val ry = 0.2f
            return LocalMask(kind, 0.5f, 0.5f, ry / max(aspect, 1e-3f), ry)
        }

        fun newRadial(aspect: Float): LocalMask = newShape(LocalKind.RADIAL, aspect)

        /** Dải mới từ mép trên (chỉnh đủ) tới giữa ảnh (hết chỉnh), hợp để chỉnh trời. */
        fun newLinear(): LocalMask = LocalMask(LocalKind.LINEAR, 0.5f, 0.05f, 0.5f, 0.5f)

        /** Vệt ngang mới giữa ảnh, hợp với đường chân trời, vệt nắng. */
        fun newBand(): LocalMask = LocalMask(LocalKind.BAND, 0.5f, 0.5f, 0.5f, 0.65f)

        fun newDrawn(): LocalMask = LocalMask(LocalKind.DRAWN, 0f, 0f, 0f, 0f, feather = 0.6f)
    }
}

/** Công thức chỉnh cục bộ (bước 0c của tầng hiệu ứng); shader GPU phải khớp. */
object LocalMath {
    const val MAX_LOCALS = 4
    const val MAX_STROKES = 80
    const val MIN_RADIUS = 0.02f
    const val EXPOSURE_STOPS = 1.5f
    const val CONTRAST_GAIN = 0.7f
    const val WARMTH_GAIN = 0.08f
    const val TINT_GAIN = 0.05f

    /** Phủ màu 100 thay được bấy nhiêu phần màu cũ, để còn chút sắc thật bên dưới. */
    const val COLOR_MIX = 0.9f
    const val COLOR_CHROMA = 0.55f

    private fun smoothstep(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun luma(c: FloatArray) = 0.2126f * c[0] + 0.7152f * c[1] + 0.0722f * c[2]

    /**
     * Mức tác động 0..1 của [m] tại điểm (u, v) của ảnh tỉ lệ [aspect] = rộng / cao. Vùng tự vẽ đọc kênh [channel] của
     * [raster]; không có thì coi như chưa vẽ gì.
     */
    fun weight(m: LocalMask, u: Float, v: Float, aspect: Float, raster: LocalRaster? = null, channel: Int = 0): Float {
        val f = m.feather.coerceIn(0.01f, 1f)
        val w = when (m.kind) {
            LocalKind.RADIAL, LocalKind.RECT, LocalKind.DIAMOND -> {
                val p = m.pre
                val px = (u - m.ax) * aspect
                val py = v - m.ay
                val x = (p.cosA * px + p.sinA * py) / (max(m.bx, MIN_RADIUS) * aspect)
                val y = (p.cosA * py - p.sinA * px) / max(m.by, MIN_RADIUS)
                1f - smoothstep(1f - f, 1f, norm(m.kind, x, y))
            }
            LocalKind.LINEAR -> 1f - smoothstep(0f, 1f, along(m, u, v, aspect))
            LocalKind.BAND -> 1f - smoothstep(1f - f, 1f, abs(along(m, u, v, aspect)))
            LocalKind.DRAWN -> if (raster == null) 0f else smoothstep(0f, f, raster.sample(channel, u - m.ax, v - m.ay))
        }
        return if (m.invert) 1f - w else w
    }

    private fun norm(kind: LocalKind, x: Float, y: Float): Float = when (kind) {
        LocalKind.RECT -> {
            // Chuẩn bậc 8: chữ nhật góc hơi tròn, viền mềm đều quanh cả bốn cạnh.
            val x4 = x * x * x * x
            val y4 = y * y * y * y
            sqrt(sqrt(sqrt(x4 * x4 + y4 * y4)))
        }
        LocalKind.DIAMOND -> abs(x) + abs(y)
        else -> sqrt(x * x + y * y)
    }

    /** Vị trí dọc đoạn A→B: 0 ở A, 1 ở B. */
    private fun along(m: LocalMask, u: Float, v: Float, aspect: Float): Float {
        val px = (u - m.ax) * aspect
        val py = v - m.ay
        val qx = (m.bx - m.ax) * aspect
        val qy = m.by - m.ay
        return (px * qx + py * qy) / max(qx * qx + qy * qy, 1e-6f)
    }

    /** Áp [m] với mức [w] lên màu [c] (r, g, b 0..1, có thể ra ngoài 0..1; kẹp ở cuối tầng hiệu ứng). */
    fun apply(c: FloatArray, m: LocalMask, w: Float) {
        if (w <= 0f) return
        val e = m.exposure / 100f
        val k = m.contrast / 100f
        val s = m.saturation / 100f
        val t = m.warmth / 100f
        val g0 = m.tint / 100f
        if (e != 0f) {
            val g = exp(EXPOSURE_STOPS * e * w * LN2)
            for (i in 0 until 3) c[i] *= g
        }
        if (k != 0f) {
            val g = 1f + CONTRAST_GAIN * k * w
            for (i in 0 until 3) c[i] = 0.5f + (c[i] - 0.5f) * g
        }
        if (s != 0f) {
            val l = luma(c)
            val g = 1f + s * w
            for (i in 0 until 3) c[i] = l + (c[i] - l) * g
        }
        if (t != 0f) {
            c[0] += WARMTH_GAIN * t * w
            c[2] -= WARMTH_GAIN * t * w
        }
        if (g0 != 0f) {
            c[0] += 0.5f * TINT_GAIN * g0 * w
            c[1] -= TINT_GAIN * g0 * w
            c[2] += 0.5f * TINT_GAIN * g0 * w
        }
        if (m.hue != 0f) {
            // Xoay sắc giữ độ sáng (ma trận hue-rotate); xám vẫn là xám.
            val co = m.pre.cosH
            val si = m.pre.sinH
            val l = luma(c)
            val r = c[0]
            val g = c[1]
            val b = c[2]
            val nr = l + co * (r - l) + si * (-0.213f * r - 0.715f * g + 0.928f * b)
            val ng = l + co * (g - l) + si * (0.143f * r + 0.140f * g - 0.283f * b)
            val nb = l + co * (b - l) + si * (-0.787f * r + 0.715f * g + 0.072f * b)
            c[0] = r + (nr - r) * w
            c[1] = g + (ng - g) * w
            c[2] = b + (nb - b) * w
        }
        if (m.color != 0f) {
            // Phủ màu giữ độ sáng: sáng tối và nếp vải bên dưới còn nguyên, chỉ sắc màu đổi.
            val tone = m.pre.tone
            val l = luma(c)
            val lc = min(max(l, 0f), 1f)
            val amp = COLOR_CHROMA * (1f - (2f * lc - 1f) * (2f * lc - 1f))
            val a = COLOR_MIX * m.color / 100f * w
            for (i in 0 until 3) c[i] += (l + tone[i] * amp - c[i]) * a
        }
    }

    internal const val DEG = 0.017453292f
    private val LN2 = ln(2f)
}
