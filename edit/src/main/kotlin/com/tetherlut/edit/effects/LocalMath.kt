package com.tetherlut.edit.effects

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt
import kotlinx.serialization.Serializable

/** Hình của một vùng chỉnh cục bộ. */
@Serializable
enum class LocalKind { RADIAL, LINEAR }

/**
 * Một vùng chỉnh cục bộ của một tấm ảnh, trong tọa độ chuẩn hóa 0..1 của cả ảnh (chưa cắt).
 *
 * - [LocalKind.RADIAL]: elip tâm ([ax], [ay]), bán trục [bx] theo chiều ngang và [by] theo chiều dọc (phần của cạnh
 *   ảnh). [feather] 0..1 là độ mềm của viền (phần bán kính dùng để chuyển dần), [invert] = chỉnh bên ngoài elip.
 * - [LocalKind.LINEAR]: dải chuyển từ điểm A ([ax], [ay], chỉnh đủ) tới điểm B ([bx], [by], hết chỉnh); [feather]
 *   không dùng; [invert] đổi phía.
 *
 * Bốn mục chỉnh, mỗi mục −100..100: [exposure] phơi sáng, [contrast] tương phản, [saturation] bão hòa, [warmth] nhiệt
 * độ màu (ấm/lạnh).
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
) {
    /** Có mục chỉnh khác 0 (vùng không chỉnh gì thì bỏ qua khi dựng ảnh). */
    val active: Boolean get() = exposure != 0f || contrast != 0f || saturation != 0f || warmth != 0f

    /** Kẹp mọi trường vào khoảng hợp lệ (đọc từ tệp hoặc kéo tay cầm ra ngoài ảnh). */
    fun clamped(): LocalMask = copy(
        ax = ax.coerceIn(-0.5f, 1.5f),
        ay = ay.coerceIn(-0.5f, 1.5f),
        bx = if (kind == LocalKind.RADIAL) bx.coerceIn(LocalMath.MIN_RADIUS, 1.5f) else bx.coerceIn(-0.5f, 1.5f),
        by = if (kind == LocalKind.RADIAL) by.coerceIn(LocalMath.MIN_RADIUS, 1.5f) else by.coerceIn(-0.5f, 1.5f),
        feather = feather.coerceIn(0f, 1f),
        exposure = exposure.coerceIn(-100f, 100f),
        contrast = contrast.coerceIn(-100f, 100f),
        saturation = saturation.coerceIn(-100f, 100f),
        warmth = warmth.coerceIn(-100f, 100f),
    )

    /** Dời cả vùng một đoạn ([dx], [dy]) theo tọa độ chuẩn hóa. */
    fun moved(dx: Float, dy: Float): LocalMask =
        if (kind == LocalKind.RADIAL) copy(ax = ax + dx, ay = ay + dy).clamped()
        else copy(ax = ax + dx, ay = ay + dy, bx = bx + dx, by = by + dy).clamped()

    companion object {
        /** Vùng tròn mới giữa ảnh, cao 40% cạnh dọc, tròn thật trên ảnh tỉ lệ [aspect] = rộng / cao. */
        fun newRadial(aspect: Float): LocalMask {
            val ry = 0.2f
            return LocalMask(LocalKind.RADIAL, 0.5f, 0.5f, ry / max(aspect, 1e-3f), ry)
        }

        /** Dải mới từ mép trên (chỉnh đủ) tới giữa ảnh (hết chỉnh), hợp để chỉnh trời. */
        fun newLinear(): LocalMask = LocalMask(LocalKind.LINEAR, 0.5f, 0.05f, 0.5f, 0.5f)
    }
}

/** Công thức chỉnh cục bộ (bước 0c của tầng hiệu ứng); shader GPU phải khớp. */
object LocalMath {
    const val MAX_LOCALS = 4
    const val MIN_RADIUS = 0.02f
    const val EXPOSURE_STOPS = 1.5f
    const val CONTRAST_GAIN = 0.7f
    const val WARMTH_GAIN = 0.08f

    private fun smoothstep(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** Mức tác động 0..1 của [m] tại điểm (u, v) của ảnh tỉ lệ [aspect] = rộng / cao. */
    fun weight(m: LocalMask, u: Float, v: Float, aspect: Float): Float {
        val w = when (m.kind) {
            LocalKind.RADIAL -> {
                val dx = (u - m.ax) / max(m.bx, MIN_RADIUS)
                val dy = (v - m.ay) / max(m.by, MIN_RADIUS)
                val d = sqrt(dx * dx + dy * dy)
                val f = m.feather.coerceIn(0.01f, 1f)
                1f - smoothstep(1f - f, 1f, d)
            }
            LocalKind.LINEAR -> {
                val px = (u - m.ax) * aspect
                val py = v - m.ay
                val qx = (m.bx - m.ax) * aspect
                val qy = m.by - m.ay
                val t = (px * qx + py * qy) / max(qx * qx + qy * qy, 1e-6f)
                1f - smoothstep(0f, 1f, t)
            }
        }
        return if (m.invert) 1f - w else w
    }

    /** Áp [m] với mức [w] lên màu [c] (r, g, b 0..1, có thể ra ngoài 0..1; kẹp ở cuối tầng hiệu ứng). */
    fun apply(c: FloatArray, m: LocalMask, w: Float) {
        if (w <= 0f) return
        val e = m.exposure / 100f
        val k = m.contrast / 100f
        val s = m.saturation / 100f
        val t = m.warmth / 100f
        if (e != 0f) {
            val g = exp(EXPOSURE_STOPS * e * w * LN2)
            for (i in 0 until 3) c[i] *= g
        }
        if (k != 0f) {
            val g = 1f + CONTRAST_GAIN * k * w
            for (i in 0 until 3) c[i] = 0.5f + (c[i] - 0.5f) * g
        }
        if (s != 0f) {
            val l = 0.2126f * c[0] + 0.7152f * c[1] + 0.0722f * c[2]
            val g = 1f + s * w
            for (i in 0 until 3) c[i] = l + (c[i] - l) * g
        }
        if (t != 0f) {
            c[0] += WARMTH_GAIN * t * w
            c[2] -= WARMTH_GAIN * t * w
        }
    }

    private val LN2 = ln(2f)
}
