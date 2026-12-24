package com.tetherlut.edit.video

import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

object WavWriter {
    /** 16-bit PCM WAV (44-byte header) with a sine tone, for the on-device self-check. */
    fun sine(sampleRate: Int, channels: Int, seconds: Int, freqHz: Int): ByteArray {
        val frames = sampleRate * seconds
        val pcm = ShortArray(frames * channels)
        for (f in 0 until frames) {
            val v = (sin(2.0 * PI * freqHz * f / sampleRate) * 12000).roundToInt().toShort()
            for (c in 0 until channels) pcm[f * channels + c] = v
        }
        return pcm16(sampleRate, channels, pcm)
    }

    /** File WAV 16 bit từ mẫu xen kênh [pcm]. */
    fun pcm16(sampleRate: Int, channels: Int, pcm: ShortArray): ByteArray {
        val dataSize = pcm.size * 2
        val out = ByteArray(44 + dataSize)
        fun put(o: Int, s: String) { for (i in s.indices) out[o + i] = s[i].code.toByte() }
        fun le32(o: Int, v: Int) { for (i in 0 until 4) out[o + i] = (v shr (8 * i)).toByte() }
        fun le16(o: Int, v: Int) { for (i in 0 until 2) out[o + i] = (v shr (8 * i)).toByte() }
        put(0, "RIFF"); le32(4, 36 + dataSize); put(8, "WAVE")
        put(12, "fmt "); le32(16, 16); le16(20, 1); le16(22, channels)
        le32(24, sampleRate); le32(28, sampleRate * channels * 2)
        le16(32, channels * 2); le16(34, 16)
        put(36, "data"); le32(40, dataSize)
        var o = 44
        for (v in pcm) { le16(o, v.toInt()); o += 2 }
        return out
    }
}
