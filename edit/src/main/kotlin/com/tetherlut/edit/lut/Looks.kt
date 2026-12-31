package com.tetherlut.edit.lut

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Chỉnh một dải màu: tâm và nửa bề rộng (độ, 0 đỏ, 60 vàng, 120 lục, 180 lơ, 240 lam); xoay, độ đậm, độ sáng. */
internal class Band(val at: Float, val reach: Float, val turn: Float = 0f, val sat: Float = 1f, val light: Float = 0f)


/** Một kiểu màu: ánh sáng chung, màu vùng tối và vùng sáng, và từng dải màu. */
internal class Look(
    /** Độ tương phản của đường cong S, 0..1 (âm thì phẳng hơn). */
    val contrast: Float = 0f,
    /** Nâng điểm đen và hạ điểm trắng (cảm giác phim, sương). */
    val fade: Float = 0f,
    val dim: Float = 0f,
    /** Sáng vùng giữa, đầu trắng và đầu đen giữ nguyên. */
    val bright: Float = 0f,
    val sat: Float = 1f,
    /** Màu cộng vào vùng tối và vùng sáng. */
    val shadow: FloatArray = NONE,
    val highlight: FloatArray = NONE,
    val bands: List<Band> = emptyList(),
    /** Chỉnh riêng màu da; tâm và bề rộng luôn là dải da. */
    val skin: Band? = null,
    /** Trắng đen: phần góp của đỏ, lục, lam vào độ sáng. */
    val mono: FloatArray? = null,
) {
    fun lut(name: String, size: Int = 33): CubeLut = BuiltInLuts.build(name, size) { r, g, b -> LookEngine.apply(this, r, g, b) }

    companion object {
        val NONE = floatArrayOf(0f, 0f, 0f)
    }
}

internal fun rgb(r: Float, g: Float, b: Float) = floatArrayOf(r, g, b)

/** Áp một [Look] lên một màu. */
internal object LookEngine {
    /** Dải màu da: tâm và nửa bề rộng (độ). */
    const val SKIN_AT = 22f
    const val SKIN_REACH = 26f

    fun apply(look: Look, r0: Float, g0: Float, b0: Float): FloatArray {
        var y = luma(r0, g0, b0)
        // Mặt phẳng màu: góc là sắc độ, bán kính là độ đậm; màu xám nằm ở tâm nên không bao giờ bị ám.
        var u = (2f * r0 - g0 - b0) / 2f
        var v = SQRT3 / 2f * (g0 - b0)
        val chroma = hypot(u, v)
        if (chroma > 1e-5f) {
            val hue = Math.toDegrees(atan2(v, u).toDouble()).toFloat()
            val keep = near(hue, SKIN_AT, SKIN_REACH)
            var turn = 0f
            var sat = look.sat
            var light = 0f
            for (b in look.bands) {
                val k = near(hue, b.at, b.reach) * (1f - keep)
                turn += k * b.turn
                sat *= 1f + k * (b.sat - 1f)
                light += k * b.light
            }
            look.skin?.let {
                turn += keep * it.turn
                sat *= 1f + keep * (it.sat - 1f)
                light += keep * it.light
            }
            val a = Math.toRadians(turn.toDouble()).toFloat()
            val uu = (u * cos(a) - v * sin(a)) * sat
            v = (u * sin(a) + v * cos(a)) * sat
            u = uu
            // Đổi sáng theo độ đậm: chỗ gần xám đổi ít để không tạo viền giữa hai dải.
            y += light * min(1f, chroma * 2.5f)
        }
        look.mono?.let { y = it[0] * r0 + it[1] * g0 + it[2] * b0; u = 0f; v = 0f }
        y = (y - look.dim * y).coerceIn(0f, 1f)
        y += look.bright * 4f * y * (1f - y) * (1f - .5f * y)
        val s = y * y * (3f - 2f * y)
        y += (s - y) * look.contrast
        y = look.fade + y * (1f - 1.6f * look.fade)
        val dark = (1f - y) * (1f - y)
        val bright = y * y
        // Tông vùng tối, vùng sáng tắt dần ở hai đầu: đen vẫn đen, trắng vẫn trắng.
        val edge = min(1f, 6f * min(y, 1f - y))
        val out = fromPlane(y, u, v)
        for (i in 0..2) out[i] += edge * (dark * look.shadow[i] + bright * look.highlight[i])
        return fit(out)
    }

    private fun luma(r: Float, g: Float, b: Float) = .2126f * r + .7152f * g + .0722f * b

    private fun fromPlane(y: Float, u: Float, v: Float): FloatArray {
        val r = 2f / 3f * u
        val g = -u / 3f + v / SQRT3
        val b = -u / 3f - v / SQRT3
        val k = y - luma(r, g, b)
        return floatArrayOf(r + k, g + k, b + k)
    }

    /** Màu tràn khỏi 0..1 thì nhạt bớt về độ sáng của chính nó, giữ sắc độ thay vì cắt cụt từng kênh. */
    private fun fit(c: FloatArray): FloatArray {
        val y = luma(c[0], c[1], c[2]).coerceIn(0f, 1f)
        var k = 1f
        for (x in c) {
            val d = x - y
            if (x > 1f && d > 0f) k = min(k, (1f - y) / d)
            if (x < 0f && d < 0f) k = min(k, -y / d)
        }
        return FloatArray(3) { y + (c[it] - y) * max(0f, k) }
    }

    /** 1 ở tâm [at], giảm trơn về 0 ở cách [reach] độ (theo vòng tròn màu). */
    private fun near(hue: Float, at: Float, reach: Float): Float {
        val d = abs(((hue - at) % 360f + 540f) % 360f - 180f)
        if (d >= reach) return 0f
        return .5f + .5f * cos(Math.PI.toFloat() * d / reach)
    }

    private val SQRT3 = sqrt(3f)
}
