package com.tetherlut.edit.video

import kotlin.math.roundToInt

object PcmShaper {
    fun outChannels(channelsIn: Int): Int = if (channelsIn >= 2) 2 else 1

    /** Interleaved 16-bit in/out; keeps channels 0 and 1, applies per-frame gain. */
    fun shape(
        input: ShortArray,
        keep: IntRange,
        channelsIn: Int,
        firstOutFrame: Long,
        sampleRate: Int,
        plan: MusicPlan,
    ): ShortArray {
        if (keep.isEmpty()) return ShortArray(0)
        val chOut = outChannels(channelsIn)
        val n = keep.last - keep.first + 1
        val out = ShortArray(n * chOut)
        for (i in 0 until n) {
            val g = plan.gain(firstOutFrame + i, sampleRate)
            val srcBase = (keep.first + i) * channelsIn
            for (c in 0 until chOut) {
                val v = (input[srcBase + c] * g).roundToInt()
                out[i * chOut + c] = v.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
        }
        return out
    }
}
