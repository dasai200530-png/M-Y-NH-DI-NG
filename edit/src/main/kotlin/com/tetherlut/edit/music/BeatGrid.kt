package com.tetherlut.edit.music

import kotlin.math.ceil

/** Lưới phách của một bài nhạc: phách thứ k rơi vào [offsetMs] + k × [periodMs]. */
data class BeatGrid(val periodMs: Double, val offsetMs: Double = 0.0) {
    init {
        require(periodMs > 0)
    }

    val bpm: Double get() = 60_000.0 / periodMs

    /** Phách đầu tiên không sớm hơn [ms] (cho phép lệch một chút xíu do làm tròn). */
    fun beatFrom(ms: Double): Double = offsetMs + ceil((ms - offsetMs) / periodMs - 0.01) * periodMs

    /** Chỗ bắt đầu lấy nhạc, không sớm hơn [fromMs], sao cho sau [introMs] của video thì rơi đúng một phách. */
    fun startFor(fromMs: Double, introMs: Double): Double = beatFrom(fromMs + introMs) - introMs
}
