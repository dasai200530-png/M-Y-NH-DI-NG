package com.tetherlut.edit.music

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Bàn trộn: đặt từng nốt vào đúng phách, rồi thêm vang và ép về âm lượng chung. Bài nào cũng nhịp 4/4. */
internal class Stage(private val frames: Int, bpm: Int, private val swing: Double = 0.0) {
    private val rate = Voices.RATE
    private val beatFrames = 60.0 * rate / bpm
    private val left = FloatArray(frames)
    private val right = FloatArray(frames)
    private val send = FloatArray(frames)
    private val cache = HashMap<String, FloatArray>()

    val beatSec: Double = 60.0 / bpm

    /** Số ô nhịp cần viết để phủ hết bài. */
    val bars: Int = (frames / (4 * beatFrames)).toInt() + 1

    /** Nhấn nhá kiểu "bơm": nhỏ đi ngay phách rồi to lại trong khoảng nửa phách. */
    private val duck = FloatArray(beatFrames.toInt() + 1) { (1 - 0.75 * exp(-it / (0.11 * rate))).toFloat() }

    /** [beat] tính trong ô nhịp [bar]; nửa phách lẻ bị đẩy trễ theo [swing]. Nốt cùng [key] chỉ tổng hợp một lần. */
    fun put(
        key: String,
        bar: Int,
        beat: Double,
        gain: Double,
        pan: Double = 0.0,
        wet: Double = 0.15,
        pump: Boolean = false,
        late: Double = 0.0,
        make: () -> FloatArray,
    ) {
        val sw = if (beat - floor(beat) in 0.4..0.6) swing else 0.0
        val at = ((bar * 4 + beat + sw) * beatFrames + late * rate).roundToInt()
        if (at !in 0 until frames) return
        val v = cache.getOrPut(key, make)
        val gl = (gain * cos((pan + 1) * PI / 4) * sqrt(2.0)).toFloat()
        val gr = (gain * sin((pan + 1) * PI / 4) * sqrt(2.0)).toFloat()
        val gs = (gain * wet).toFloat()
        for (i in 0 until minOf(v.size, frames - at)) {
            var x = v[i]
            if (pump) x *= duck[((at + i) % beatFrames).toInt()]
            left[at + i] += gl * x
            right[at + i] += gr * x
            send[at + i] += gs * x
        }
    }

    fun piano(bar: Int, beat: Double, midi: Int, beats: Double, gain: Double, pan: Double = 0.0, wet: Double = 0.25) =
        put("p$midi/$beats", bar, beat, gain, pan, wet) { Voices.piano(midi, beats * beatSec) }

    fun ep(bar: Int, beat: Double, midi: Int, beats: Double, gain: Double, pan: Double = 0.0) =
        put("e$midi/$beats", bar, beat, gain, pan, 0.2) { Voices.electricPiano(midi, beats * beatSec) }

    fun strings(
        bar: Int, beat: Double, midi: Int, beats: Double, gain: Double,
        pan: Double = 0.0, pump: Boolean = false, attack: Double = 0.35,
    ) = put("s$midi/$beats/$attack", bar, beat, gain, pan, 0.35, pump) { Voices.strings(midi, beats * beatSec, attack) }

    fun bass(bar: Int, beat: Double, midi: Int, beats: Double, gain: Double, pump: Boolean = false) =
        put("b$midi/$beats", bar, beat, gain, 0.0, 0.0, pump) { Voices.bass(midi, beats * beatSec) }

    fun flute(bar: Int, beat: Double, midi: Int, beats: Double, gain: Double, pan: Double = 0.1) =
        put("f$midi/$beats", bar, beat, gain, pan, 0.35) { Voices.flute(midi, beats * beatSec) }

    fun bell(bar: Int, beat: Double, midi: Int, beats: Double, gain: Double, pan: Double = 0.15) =
        put("l$midi/$beats", bar, beat, gain, pan, 0.35) { Voices.bell(midi, beats * beatSec) }

    fun synth(bar: Int, beat: Double, midi: Int, beats: Double, gain: Double, pan: Double = 0.0) =
        put("y$midi/$beats", bar, beat, gain, pan, 0.22, pump = true) { Voices.synthPluck(midi, beats * beatSec) }

    fun guitar(bar: Int, beat: Double, midi: Int, beats: Double, gain: Double, pan: Double = 0.0, late: Double = 0.0) =
        put("g$midi/$beats", bar, beat, gain, pan, 0.2, late = late) { Voices.pluck(midi, beats * beatSec, 0.997, 0.55) }

    /** Đàn tranh: dây gảy sáng và ngân dài hơn. */
    fun zither(bar: Int, beat: Double, midi: Int, beats: Double, gain: Double, pan: Double = 0.0, late: Double = 0.0) =
        put("z$midi/$beats", bar, beat, gain, pan, 0.3, late = late) { Voices.pluck(midi, beats * beatSec, 0.9985, 0.25) }

    fun kick(bar: Int, beat: Double, gain: Double, hard: Boolean = false) =
        put("k$hard", bar, beat, gain, 0.0, 0.02) { Voices.kick(hard) }

    fun drum(bar: Int, beat: Double, midi: Int, gain: Double, pan: Double = 0.0) =
        put("d$midi", bar, beat, gain, pan, 0.3) { Voices.drum(midi, 0.7) }

    fun snare(bar: Int, beat: Double, gain: Double) = put("sn", bar, beat, gain, 0.0, 0.12) { Voices.snare() }

    fun clap(bar: Int, beat: Double, gain: Double) = put("cl", bar, beat, gain, 0.0, 0.2) { Voices.clap() }

    fun hat(bar: Int, beat: Double, gain: Double, open: Boolean = false, pan: Double = 0.25) =
        put("h$open", bar, beat, gain, pan, 0.03) { if (open) Voices.hat(0.28, 13.0) else Voices.hat(0.07, 70.0) }

    fun shaker(bar: Int, beat: Double, gain: Double) =
        put("sh", bar, beat, gain, -0.3, 0.05) { Voices.hat(0.1, 32.0, 14, 0.02) }

    fun cymbal(bar: Int, beat: Double, gain: Double) =
        put("cy", bar, beat, gain, 0.1, 0.3) { Voices.hat(2.2, 2.2, 15) }

    /** Vang kiểu Schroeder (4 bộ trễ hồi tiếp + 2 allpass); hai tai dùng độ trễ khác nhau ([spread]). */
    private fun reverb(input: FloatArray, spread: Int): FloatArray {
        val out = FloatArray(input.size)
        for (d in intArrayOf(1557, 1617, 1491, 1422)) {
            val line = FloatArray(d + spread)
            var p = 0
            var lp = 0f
            for (i in input.indices) {
                val y = line[p]
                lp += 0.72f * (y - lp)
                line[p] = input[i] + 0.82f * lp
                out[i] += 0.25f * y
                if (++p == line.size) p = 0
            }
        }
        for (d in intArrayOf(556, 341)) {
            val line = FloatArray(d + spread)
            var p = 0
            for (i in out.indices) {
                val b = line[p]
                val v = out[i] + 0.5f * b
                line[p] = v
                out[i] = b - 0.5f * v
                if (++p == line.size) p = 0
            }
        }
        return out
    }

    /** PCM 16 bit xen kênh trái/phải, độ to trung bình như nhau giữa các bài, không vỡ tiếng. */
    fun master(): ShortArray {
        val wl = reverb(send, 0)
        val wr = reverb(send, 23)
        var sum = 0.0
        for (i in 0 until frames) {
            left[i] += wl[i]
            right[i] += wr[i]
            sum += left[i].toDouble() * left[i] + right[i].toDouble() * right[i]
        }
        val gain = (TARGET_RMS / sqrt(sum / (2.0 * frames)).coerceAtLeast(1e-6)).toFloat()
        val out = ShortArray(frames * 2)
        for (i in 0 until frames) {
            out[2 * i] = limit(gain * left[i])
            out[2 * i + 1] = limit(gain * right[i])
        }
        return out
    }

    /** Dưới [KNEE] giữ nguyên, trên đó cong dần và không bao giờ tới 1. */
    private fun limit(x: Float): Short {
        val a = abs(x)
        val y = if (a <= KNEE) a else KNEE + (CEIL - KNEE) * (1 - exp(-(a - KNEE) / (CEIL - KNEE)))
        return ((if (x < 0) -y else y) * 32767f).roundToInt().toShort()
    }

    private companion object {
        const val TARGET_RMS = 0.16
        const val KNEE = 0.6f
        const val CEIL = 0.97f
    }
}
