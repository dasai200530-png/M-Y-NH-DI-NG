package com.tetherlut.edit.lut

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Bộ LUT "Thiên nhiên". Mỗi kiểu chỉnh riêng từng dải màu (lá, trời, biển, nắng) nên cảnh đổi hẳn mà da người vẫn giữ
 * tông: dải da ([SKIN]) không bị xoay màu, chỉ chịu ánh sáng chung của kiểu đó.
 */
object NatureLuts {
    /** Chỉnh một dải màu: tâm và nửa bề rộng (độ, 0 đỏ, 60 vàng, 120 lục, 180 lơ, 240 lam); xoay, độ đậm, độ sáng. */
    private class Band(val at: Float, val reach: Float, val turn: Float = 0f, val sat: Float = 1f, val light: Float = 0f)

    private class Look(
        /** Độ tương phản của đường cong S, 0..1 (âm thì phẳng hơn). */
        val contrast: Float = 0f,
        /** Nâng điểm đen và hạ điểm trắng (cảm giác phim, sương). */
        val fade: Float = 0f,
        val dim: Float = 0f,
        val sat: Float = 1f,
        /** Màu cộng vào vùng tối và vùng sáng. */
        val shadow: FloatArray = NONE,
        val highlight: FloatArray = NONE,
        val bands: List<Band> = emptyList(),
    )

    val all: List<Pair<String, CubeLut>> by lazy { looks.map { (name, look) -> name to BuiltInLuts.build(name) { r, g, b -> apply(look, r, g, b) } } }

    private val NONE = floatArrayOf(0f, 0f, 0f)
    private fun rgb(r: Float, g: Float, b: Float) = floatArrayOf(r, g, b)

    private val looks: List<Pair<String, Look>> = listOf(
        "Rừng xanh" to Look(
            contrast = .25f, shadow = rgb(-.012f, .006f, .004f), highlight = rgb(.012f, .006f, -.012f),
            bands = listOf(Band(95f, 62f, turn = 20f, sat = 1.2f, light = -.06f), Band(215f, 50f, sat = .9f)),
        ),
        "Biển trong" to Look(
            contrast = .12f, highlight = rgb(0f, .006f, .01f),
            bands = listOf(Band(205f, 55f, turn = -14f, sat = 1.3f, light = .05f), Band(100f, 45f, sat = 1.05f)),
        ),
        "Trời xanh" to Look(
            contrast = .28f, sat = 1.04f,
            bands = listOf(Band(215f, 50f, turn = 4f, sat = 1.35f, light = -.09f), Band(100f, 50f, sat = 1.12f)),
        ),
        "Hoàng hôn" to Look(
            contrast = .2f, shadow = rgb(.02f, -.014f, .034f), highlight = rgb(.075f, .01f, -.075f),
            bands = listOf(Band(45f, 28f, turn = -6f, sat = 1.22f), Band(225f, 50f, turn = 14f, sat = .95f), Band(110f, 45f, turn = -14f, sat = .85f)),
        ),
        "Bình minh" to Look(
            contrast = -.12f, fade = .035f, shadow = rgb(.012f, .002f, .022f), highlight = rgb(.028f, .006f, .004f),
            bands = listOf(Band(215f, 55f, turn = 10f, sat = .82f, light = .04f), Band(100f, 50f, sat = .82f, light = .02f)),
        ),
        "Sương núi" to Look(
            contrast = -.2f, fade = .06f, sat = .86f, shadow = rgb(-.008f, .008f, .024f), highlight = rgb(-.006f, .002f, .012f),
            bands = listOf(Band(100f, 55f, turn = 14f, sat = .72f, light = .01f), Band(215f, 50f, sat = .8f)),
        ),
        "Mùa thu" to Look(
            contrast = .16f, highlight = rgb(.02f, .006f, -.02f), shadow = rgb(.01f, 0f, -.006f),
            bands = listOf(Band(90f, 58f, turn = -46f, sat = 1.12f, light = .01f), Band(215f, 50f, turn = -6f, sat = .82f)),
        ),
        "Đồng lúa" to Look(
            contrast = .14f, highlight = rgb(.026f, .014f, -.03f),
            bands = listOf(Band(80f, 45f, turn = -10f, sat = 1.25f, light = .05f), Band(210f, 50f, turn = -6f, sat = 1.1f)),
        ),
        "Đồng hoa" to Look(
            contrast = .1f, fade = .012f, sat = 1.06f,
            bands = listOf(Band(325f, 38f, sat = 1.3f, light = .02f), Band(280f, 30f, sat = 1.25f), Band(62f, 18f, sat = 1.2f), Band(110f, 45f, turn = 8f, sat = 1.12f, light = .05f), Band(215f, 45f, sat = 1.15f, light = .03f)),
        ),
        "Trời sao" to Look(
            contrast = .3f, dim = .03f, sat = .96f, shadow = rgb(-.014f, .002f, .036f), highlight = rgb(.012f, .006f, -.004f),
            bands = listOf(Band(225f, 60f, turn = 6f, sat = 1.25f), Band(100f, 50f, turn = 14f, sat = .7f, light = -.04f)),
        ),
    )

    /** Dải màu da: tâm và nửa bề rộng (độ). */
    internal const val SKIN_AT = 22f
    private const val SKIN_REACH = 26f

    private fun apply(look: Look, r0: Float, g0: Float, b0: Float): FloatArray {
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
            val a = Math.toRadians(turn.toDouble()).toFloat()
            val uu = (u * cos(a) - v * sin(a)) * sat
            v = (u * sin(a) + v * cos(a)) * sat
            u = uu
            // Đổi sáng theo độ đậm: chỗ gần xám đổi ít để không tạo viền giữa hai dải.
            y += light * min(1f, chroma * 2.5f)
        }
        y = (y - look.dim * y).coerceIn(0f, 1f)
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
