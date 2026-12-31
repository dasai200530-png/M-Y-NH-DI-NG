package com.tetherlut.edit.video

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class WavWriterTest {
    private fun le32(b: ByteArray, o: Int) =
        (b[o].toInt() and 255) or ((b[o + 1].toInt() and 255) shl 8) or
            ((b[o + 2].toInt() and 255) shl 16) or ((b[o + 3].toInt() and 255) shl 24)

    private fun le16(b: ByteArray, o: Int) = (b[o].toInt() and 255) or ((b[o + 1].toInt() and 255) shl 8)

    @Test
    fun header() {
        val w = WavWriter.sine(44100, 2, 1, 440)
        assertEquals(44 + 176_400, w.size)
        assertEquals("RIFF", String(w, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(w, 8, 4, Charsets.US_ASCII))
        assertEquals(2, le16(w, 22))
        assertEquals(44100, le32(w, 24))
        assertEquals(176_400, le32(w, 40))
    }
}
