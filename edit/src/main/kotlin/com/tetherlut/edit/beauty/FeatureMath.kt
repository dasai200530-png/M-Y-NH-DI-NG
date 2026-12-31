package com.tetherlut.edit.beauty

import kotlin.math.max

/**
 * Răng và mắt (bước sau làm mịn/trắng da, trước làm phẳng áo), chỉ trong mặt nạ răng / mắt của [SkinMasks].
 * Mỗi bước chỉ tác động lên đúng loại điểm ảnh cần sửa, nên vùng mặt nạ hơi rộng cũng không lộ:
 * - Trắng răng: điểm sáng (răng) và không đỏ (không phải môi, lợi): bớt vàng, bớt bão hòa, sáng lên nhẹ.
 * - Sáng mắt: điểm sáng (lòng trắng) sáng hơn và bớt đỏ; điểm tối (mống mắt) đậm màu và trong hơn.
 * Shader `BeautyShaderSource` dùng đúng các công thức và hằng này.
 */
object FeatureMath {
    const val TEETH_YELLOW = 0.7f
    const val TEETH_DESAT = 0.35f
    const val TEETH_LIFT = 0.12f
    const val EYE_WHITE_LIFT = 0.15f
    const val EYE_RED = 0.5f
    const val EYE_IRIS_SAT = 0.35f
    const val EYE_IRIS_LIFT = 0.12f

    private fun luma(c: FloatArray) = 0.2126f * c[0] + 0.7152f * c[1] + 0.0722f * c[2]

    fun smoothstep(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** [amount] 0..100, [m] = mask 0..1. */
    fun teeth(c: FloatArray, amount: Float, m: Float) {
        val t = amount / 100f * m
        val gate = smoothstep(0.25f, 0.5f, luma(c)) * (1f - smoothstep(0.08f, 0.2f, c[0] - c[1]))
        val k = t * gate
        if (k <= 0f) return
        val y = max(0f, (c[0] + c[1]) * 0.5f - c[2])
        c[2] += y * TEETH_YELLOW * k
        val g = luma(c)
        for (i in 0 until 3) c[i] = g + (c[i] - g) * (1f - TEETH_DESAT * k)
        for (i in 0 until 3) c[i] += (1f - c[i]) * TEETH_LIFT * k
    }

    /** [amount] 0..100, [m] = mask 0..1. */
    fun eyes(c: FloatArray, amount: Float, m: Float) {
        val t = amount / 100f * m
        if (t <= 0f) return
        val white = smoothstep(0.35f, 0.65f, luma(c))
        for (i in 0 until 3) c[i] += (1f - c[i]) * EYE_WHITE_LIFT * t * white
        val red = max(0f, c[0] - (c[1] + c[2]) * 0.5f)
        c[0] -= red * EYE_RED * t * white
        val iris = 1f - white
        val g = luma(c)
        for (i in 0 until 3) c[i] = (g + (c[i] - g) * (1f + EYE_IRIS_SAT * t * iris)) * (1f + EYE_IRIS_LIFT * t * iris)
    }
}
