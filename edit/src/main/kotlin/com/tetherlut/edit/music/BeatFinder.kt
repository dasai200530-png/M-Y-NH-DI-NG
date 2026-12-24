package com.tetherlut.edit.music

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Dò phách của bài nhạc người dùng nạp: tìm chu kỳ và điểm bắt đầu sao cho các tiếng gõ (trống, gảy) rơi đều vào lưới nhất.
 * Chỉ đúng với nhạc giữ nhịp đều; nhạc không có phách rõ thì trả null.
 */
object BeatFinder {
    /** Chỉ cần nghe chừng này giây. */
    const val MAX_SEC = 60
    private const val HOPS = 100
    private const val MIN_BPM = 62.0
    private const val MAX_BPM = 188.0
    private const val MIN_SEC = 6

    /** Độ chắc chắn tối thiểu (số độ lệch chuẩn). Tiếng ồn hay tiếng gõ lộn xộn cũng có lưới "khớp nhất", cỡ 4–6. */
    private const val MIN_SURE = 8.0

    /** [pcm] một kênh, biên độ tuỳ ý. Lưới trả về tính từ đầu [pcm]. */
    fun find(pcm: FloatArray, rate: Int): BeatGrid? {
        val hop = rate / HOPS
        val hz = rate.toDouble() / hop
        val env = onsets(pcm, rate, hop)
        if (env.size < MIN_SEC * hz) return null
        val mean = env.average()
        if (mean <= 1e-9) return null
        val spread = sqrt(env.sumOf { (it - mean) * (it - mean) } / env.size)

        var bestScore = 0.0
        var bestMean = 0.0
        var bestPeriod = 0.0
        var bestPhase = 0.0
        var period = 60.0 * hz / MAX_BPM
        while (period <= 60.0 * hz / MIN_BPM) {
            // Chuộng tempo quanh 118: nửa tempo hay gấp đôi tempo luôn khớp gần như nhau.
            val octave = ln(60.0 * hz / period / 118.0) / ln(2.0)
            val prior = exp(-0.5 * octave * octave / 0.36)
            var phase = 0.0
            while (phase < period) {
                var sum = 0.0
                var n = 0
                var t = phase
                while (t < env.size - 1) {
                    val i = t.toInt()
                    val f = (t - i).toFloat()
                    sum += env[i] * (1 - f) + env[i + 1] * f
                    n++
                    t += period
                }
                val m = sum / n
                if ((m - mean) * prior > bestScore) {
                    bestScore = (m - mean) * prior
                    bestMean = m
                    bestPeriod = period
                    bestPhase = phase
                }
                phase += 1.0
            }
            period *= 1.0004
        }
        if (bestPeriod == 0.0) return null
        if ((bestMean - mean) / spread * sqrt(env.size / bestPeriod) < MIN_SURE) return null
        val ms = 1000.0 / hz
        return BeatGrid(bestPeriod * ms, bestPhase * ms)
    }

    /** Độ "gõ" theo thời gian (100 mẫu/giây): mức tăng năng lượng của ba dải trầm, trung, cao. */
    private fun onsets(pcm: FloatArray, rate: Int, hop: Int): FloatArray {
        val n = minOf(pcm.size / hop, MAX_SEC * HOPS)
        val out = FloatArray(n)
        val low = 1 - exp(-2 * PI * 180 / rate)
        val high = 1 - exp(-2 * PI * 3500 / rate)
        var a = 0.0
        var b = 0.0
        val energy = Array(3) { DoubleArray(n) }
        for (k in 0 until n) {
            var e0 = 0.0
            var e1 = 0.0
            var e2 = 0.0
            for (i in k * hop until (k + 1) * hop) {
                val x = pcm[i].toDouble()
                a += low * (x - a)
                b += high * (x - b)
                e0 += a * a
                e1 += (b - a) * (b - a)
                e2 += (x - b) * (x - b)
            }
            energy[0][k] = e0
            energy[1][k] = e1
            energy[2][k] = e2
        }
        for ((which, band) in energy.withIndex()) {
            // Trống trầm nói rõ phách nhất.
            val weight = if (which == 0) 1.6 else 1.0
            val floor = band.average() * 0.02 + 1e-12
            val rise = DoubleArray(n)
            for (k in 1 until n) rise[k] = max(0.0, ln((band[k] + floor) / (band[k - 1] + floor)))
            val m = rise.average().coerceAtLeast(1e-9)
            for (k in 0 until n) out[k] += (weight * rise[k] / m).toFloat()
        }
        // Làm mềm một chút để lệch vài mili giây vẫn tính là trúng phách.
        return FloatArray(n) { k -> 0.25f * out[max(0, k - 1)] + 0.5f * out[k] + 0.25f * out[minOf(n - 1, k + 1)] }
    }
}
