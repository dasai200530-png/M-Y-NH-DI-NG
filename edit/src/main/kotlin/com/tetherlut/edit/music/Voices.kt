package com.tetherlut.edit.music

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random

/** Nhạc cụ tổng hợp: mỗi hàm trả một nốt (mono, biên độ khoảng ±1). Luôn cho cùng kết quả với cùng tham số. */
internal object Voices {
    const val RATE = 44_100

    fun freq(midi: Int): Double = 440.0 * 2.0.pow((midi - 69) / 12.0)

    private fun frames(sec: Double) = (sec * RATE).toInt().coerceAtLeast(1)

    /** Cộng một sóng sin tắt dần (hằng số thời gian [tau] giây) vào [out]; đệ quy hai bước nên không gọi sin từng mẫu. */
    private fun partial(out: FloatArray, f: Double, amp: Double, tau: Double) {
        if (f >= RATE * 0.45) return
        val w = 2 * PI * f / RATE
        val d = exp(-1.0 / (tau * RATE))
        val k = 2 * cos(w) * d
        val d2 = d * d
        var y1 = -sin(w) / d
        var y0 = 0.0
        for (i in out.indices) {
            out[i] += (amp * y0).toFloat()
            val n = k * y0 - d2 * y1
            y1 = y0
            y0 = n
        }
    }

    /** Vào trong [a] giây, ra trong [r] giây cuối. */
    private fun edges(out: FloatArray, a: Double, r: Double): FloatArray {
        val na = min(frames(a), out.size)
        for (i in 0 until na) out[i] *= i.toFloat() / na
        val nr = min(frames(r), out.size)
        for (i in 0 until nr) out[out.size - 1 - i] *= i.toFloat() / nr
        return out
    }

    fun piano(midi: Int, sec: Double): FloatArray {
        val out = FloatArray(frames(sec + 0.25))
        val f = freq(midi)
        val base = 2.4 * 2.0.pow((60 - midi) / 24.0)
        for (n in 1..8) {
            val fn = n * f * sqrt(1 + 0.0004 * n * n)
            partial(out, fn, 0.55 * n.toDouble().pow(-1.35), base / (1 + 0.55 * (n - 1)))
        }
        val rnd = Random(midi)
        for (i in 0 until min(400, out.size)) out[i] += (0.05 * (rnd.nextDouble() - 0.5) * (1 - i / 400.0)).toFloat()
        return edges(out, 0.003, 0.25)
    }

    /** Piano điện kiểu Rhodes. */
    fun electricPiano(midi: Int, sec: Double): FloatArray {
        val out = FloatArray(frames(sec + 0.2))
        val w = 2 * PI * freq(midi) / RATE
        for (i in out.indices) {
            val t = i.toDouble() / RATE
            val index = 1.1 * exp(-3.2 * t) + 0.15
            out[i] = (0.6 * exp(-1.1 * t) * sin(w * i + index * sin(w * i))).toFloat()
        }
        return edges(out, 0.004, 0.2)
    }

    /** Dây gảy (Karplus–Strong): ukulele, guitar, đàn tranh tuỳ [damp] và [soft]. */
    fun pluck(midi: Int, sec: Double, damp: Double, soft: Double): FloatArray {
        val out = FloatArray(frames(sec + 0.1))
        val period = RATE / freq(midi) - 0.5
        val n = period.toInt()
        val frac = period - n
        // Bộ trễ phần lẻ (allpass) để dây đúng cao độ.
        val c = (1 - frac) / (1 + frac)
        val rnd = Random(midi * 31)
        val line = DoubleArray(n)
        var lp = 0.0
        for (i in 0 until n) {
            lp += (1 - soft) * ((rnd.nextDouble() * 2 - 1) - lp)
            line[i] = lp
        }
        val mean = line.average()
        var peak = 1e-9
        for (i in 0 until n) {
            line[i] -= mean
            peak = max(peak, abs(line[i]))
        }
        var p = 0
        var prev = 0.0
        var apIn = 0.0
        var apOut = 0.0
        for (i in out.indices) {
            val x = line[p]
            out[i] = (0.8 * x / peak).toFloat()
            val avg = damp * 0.5 * (x + prev)
            prev = x
            val ap = c * avg + apIn - c * apOut
            apIn = avg
            apOut = ap
            line[p] = ap
            p = (p + 1) % n
        }
        return edges(out, 0.001, 0.1)
    }

    /** Dàn dây / pad ấm: hai dây lệch nhau vài cent, vào ra chậm. */
    fun strings(midi: Int, sec: Double, attack: Double): FloatArray {
        val out = FloatArray(frames(sec + 0.5))
        val f = freq(midi)
        for (detune in doubleArrayOf(0.9975, 1.0025)) {
            for (h in 1..9) partial(out, f * h * detune, 0.22 / h * exp(-0.16 * (h - 1)), 60.0)
        }
        return edges(out, attack, 0.5)
    }

    fun bass(midi: Int, sec: Double): FloatArray {
        val out = FloatArray(frames(sec + 0.06))
        val f = freq(midi)
        partial(out, f, 0.9, 1.6)
        partial(out, 2 * f, 0.38, 0.7)
        partial(out, 3 * f, 0.16, 0.35)
        for (i in out.indices) out[i] = tanh(1.2f * out[i])
        return edges(out, 0.005, 0.06)
    }

    /** Synth gảy: răng cưa giới hạn dải, bộ lọc khép dần. */
    fun synthPluck(midi: Int, sec: Double): FloatArray {
        val out = FloatArray(frames(sec + 0.15))
        val f = freq(midi)
        for (detune in doubleArrayOf(0.996, 1.004)) {
            for (h in 1..14) partial(out, f * h * detune, 0.3 / h, 0.42 / (1 + 0.28 * (h - 1)))
        }
        return edges(out, 0.003, 0.08)
    }

    /** Sáo: sin có rung nhẹ và chút hơi. */
    fun flute(midi: Int, sec: Double): FloatArray {
        val out = FloatArray(frames(sec + 0.12))
        val f = freq(midi)
        val rnd = Random(midi * 7)
        var ph = 0.0
        var breath = 0.0
        for (i in out.indices) {
            val t = i.toDouble() / RATE
            val vib = 1 + 0.005 * sin(2 * PI * 5.2 * t) * min(1.0, t / 0.35)
            ph += 2 * PI * f * vib / RATE
            breath += 0.25 * ((rnd.nextDouble() * 2 - 1) - breath)
            out[i] = (0.55 * sin(ph) + 0.13 * sin(2 * ph) + 0.05 * sin(3 * ph) + 0.035 * breath).toFloat()
        }
        return edges(out, 0.05, 0.12)
    }

    fun bell(midi: Int, sec: Double): FloatArray {
        val out = FloatArray(frames(sec + 0.6))
        val f = freq(midi)
        partial(out, f, 0.6, 0.9)
        partial(out, 2.756 * f, 0.2, 0.28)
        partial(out, 5.404 * f, 0.08, 0.1)
        return edges(out, 0.001, 0.3)
    }

    fun kick(hard: Boolean): FloatArray {
        val out = FloatArray(frames(if (hard) 0.3 else 0.26))
        var ph = 0.0
        val top = if (hard) 120.0 else 70.0
        for (i in out.indices) {
            val t = i.toDouble() / RATE
            ph += 2 * PI * (48 + top * exp(-t * 34)) / RATE
            out[i] = tanh((if (hard) 1.7 else 1.1) * sin(ph) * exp(-t * 11)).toFloat()
        }
        return edges(out, 0.0008, 0.05)
    }

    /** Trống lớn kiểu taiko / trống hội. */
    fun drum(midi: Int, sec: Double): FloatArray {
        val out = FloatArray(frames(sec))
        val f = freq(midi)
        val rnd = Random(midi)
        var ph = 0.0
        var lp = 0.0
        for (i in out.indices) {
            val t = i.toDouble() / RATE
            ph += 2 * PI * f * (1 + 0.5 * exp(-t * 28)) / RATE
            lp += 0.12 * ((rnd.nextDouble() * 2 - 1) - lp)
            out[i] = tanh(1.5 * sin(ph) * exp(-t * 6.5) + 1.8 * lp * exp(-t * 45)).toFloat()
        }
        return edges(out, 0.0008, 0.05)
    }

    fun snare(): FloatArray {
        val out = FloatArray(frames(0.2))
        val rnd = Random(3)
        var lp = 0.0
        for (i in out.indices) {
            val t = i.toDouble() / RATE
            val n = rnd.nextDouble() * 2 - 1
            lp += 0.45 * (n - lp)
            out[i] = (0.45 * sin(2 * PI * 188 * t) * exp(-t * 28) + 0.6 * (n - 0.6 * lp) * exp(-t * 24)).toFloat()
        }
        return edges(out, 0.0005, 0.03)
    }

    /** Ba tiếng rất sát nhau rồi mới tới đuôi. */
    fun clap(): FloatArray {
        val out = FloatArray(frames(0.2))
        val rnd = Random(5)
        var lp = 0.0
        var slow = 0.0
        for (i in out.indices) {
            val t = i.toDouble() / RATE
            lp += 0.4 * ((rnd.nextDouble() * 2 - 1) - lp)
            slow += 0.08 * (lp - slow)
            val e = if (t < 0.02) exp(-(t % 0.0095) * 320) else exp(-(t - 0.02) * 26)
            out[i] = (1.5 * (lp - slow) * e).toFloat()
        }
        return edges(out, 0.0005, 0.03)
    }

    /** Tiếng xì cao: hi-hat ([decay] lớn = ngắn), shaker, cymbal. */
    fun hat(sec: Double, decay: Double, seed: Int = 9, attack: Double = 0.0005): FloatArray {
        val out = FloatArray(frames(sec))
        val rnd = Random(seed)
        var x1 = 0.0
        var y1 = 0.0
        for (i in out.indices) {
            val x = rnd.nextDouble() * 2 - 1
            // Lọc thông cao khoảng 6 kHz.
            val y = 0.52 * (y1 + x - x1)
            x1 = x
            y1 = y
            out[i] = (0.9 * y * exp(-i.toDouble() / RATE * decay)).toFloat()
        }
        return edges(out, attack, 0.02)
    }

    /** Chuông xe tuyết. */
    fun sleigh(): FloatArray {
        val out = FloatArray(frames(0.16))
        for ((k, f) in doubleArrayOf(4100.0, 5230.0, 6480.0, 7710.0, 9050.0).withIndex()) partial(out, f, 0.14, 0.05 - 0.005 * k)
        val h = hat(0.16, 45.0, 12)
        for (i in out.indices) out[i] += 0.4f * h[i]
        return edges(out, 0.002, 0.03)
    }

    /** Tiếng gió tăng dần rồi ngắt, để dẫn vào đoạn chính. */
    fun riser(sec: Double): FloatArray {
        val out = FloatArray(frames(sec))
        val rnd = Random(21)
        var lp = 0.0
        for (i in out.indices) {
            val p = i.toDouble() / out.size
            lp += (0.02 + 0.5 * p * p) * ((rnd.nextDouble() * 2 - 1) - lp)
            out[i] = (0.8 * lp * p * p).toFloat()
        }
        return edges(out, 0.01, 0.01)
    }

    /** Tiếng lách tách của đĩa than. */
    fun crackle(sec: Double): FloatArray {
        val out = FloatArray(frames(sec))
        val rnd = Random(77)
        var v = 0.0
        for (i in out.indices) {
            if (rnd.nextDouble() < 0.0004) v = (rnd.nextDouble() * 2 - 1) * 0.6
            v *= 0.82
            out[i] = (v + 0.012 * (rnd.nextDouble() * 2 - 1)).toFloat()
        }
        return out
    }
}
