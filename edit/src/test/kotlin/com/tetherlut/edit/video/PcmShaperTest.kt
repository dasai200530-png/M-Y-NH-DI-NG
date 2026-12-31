package com.tetherlut.edit.video

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PcmShaperTest {
    private val s = 1_000_000L
    private val plain = MusicPlan.of(180 * s, 0, 20 * s)

    @Test
    fun outChannels() {
        assertEquals(1, PcmShaper.outChannels(1))
        assertEquals(2, PcmShaper.outChannels(2))
        assertEquals(2, PcmShaper.outChannels(6))
    }

    @Test
    fun sixChannelsKeepFirstTwo() {
        val out = PcmShaper.shape(shortArrayOf(1, 2, 3, 4, 5, 6), 0 until 1, 6, 100_000, 48000, plain)
        assertArrayEquals(shortArrayOf(1, 2), out)
    }

    @Test
    fun monoGainApplied() {
        val total = plain.totalFrames(48000)
        val frame = total - plain.fadeOutUs * 48000 / s / 2
        val out = PcmShaper.shape(shortArrayOf(1000), 0 until 1, 1, frame, 48000, plain)
        assertArrayEquals(shortArrayOf(500), out)
    }

    @Test
    fun maxStaysMax() {
        val out = PcmShaper.shape(shortArrayOf(Short.MAX_VALUE), 0 until 1, 1, 100_000, 48000, plain)
        assertArrayEquals(shortArrayOf(Short.MAX_VALUE), out)
    }

    @Test
    fun keepRangeSizesOutput() {
        val out = PcmShaper.shape(shortArrayOf(1, 2, 3, 4, 5, 6, 7, 8), 1 until 3, 2, 100_000, 48000, plain)
        assertEquals(4, out.size)
        assertArrayEquals(shortArrayOf(3, 4, 5, 6), out)
    }
}
