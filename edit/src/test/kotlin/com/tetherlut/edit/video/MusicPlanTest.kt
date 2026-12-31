package com.tetherlut.edit.video

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MusicPlanTest {
    private val s = 1_000_000L

    @Test
    fun longMusicStartingAtZero() {
        assertEquals(MusicPlan(0, 20 * s, 0, 2 * s, false), MusicPlan.of(180 * s, 0, 20 * s))
    }

    @Test
    fun shorterMusicEndsWithSilence() {
        val p = MusicPlan.of(10 * s, 0, 20 * s)
        assertEquals(10 * s, p.lengthUs)
        assertEquals(2 * s, p.fadeOutUs)
        assertTrue(p.shorterThanVideo)
    }

    @Test
    fun fadeOutIsQuarterOfShortLength() {
        assertEquals(1_500_000L, MusicPlan.of(6 * s, 0, 20 * s).fadeOutUs)
    }

    @Test
    fun midSongStartFadesIn() {
        assertEquals(300_000L, MusicPlan.of(180 * s, 30 * s, 20 * s).fadeInUs)
    }

    @Test
    fun startNearEndIsClamped() {
        val p = MusicPlan.of(180 * s, 179_500_000L, 20 * s)
        assertEquals(179 * s, p.startUs)
        assertEquals(1 * s, p.lengthUs)
    }

    @Test
    fun problemForTinyFile() {
        assertEquals("File nhạc quá ngắn (dưới 1 giây)", MusicPlan.problem(800_000))
        assertNull(MusicPlan.problem(1_000_000))
    }

    @Test
    fun gainRamps() {
        val p = MusicPlan.of(180 * s, 30 * s, 20 * s)
        assertEquals(0f, p.gain(0, 48000), 1e-6f)
        assertEquals(0.5f, p.gain(7200, 48000), 1e-3f)
        assertEquals(1f, p.gain(p.totalFrames(48000) / 2, 48000), 1e-6f)
        val q = MusicPlan.of(180 * s, 0, 20 * s)
        assertTrue(q.gain(q.totalFrames(48000) - 1, 48000) < 0.001f)
        assertEquals(0f, q.gain(q.totalFrames(48000), 48000))
        assertEquals(0f, q.gain(q.totalFrames(48000) + 5, 48000))
        assertEquals(1f, q.gain(0, 48000), 1e-6f)
    }

    @Test
    fun totalFrames() {
        assertEquals(882_000L, MusicPlan.of(180 * s, 0, 20 * s).totalFrames(44100))
    }

    @Test
    fun trimSkipsBeforeStart() {
        val p = MusicPlan.of(180 * s, 30 * s, 20 * s)
        assertEquals(480 until 1024, MusicTrim.keep(29_990_000L, 1024, 48000, p, 0))
    }

    @Test
    fun trimChunkBeforeStartIsEmpty() {
        val p = MusicPlan.of(180 * s, 30 * s, 20 * s)
        assertTrue(MusicTrim.keep(29_000_000L, 1024, 48000, p, 0).isEmpty())
    }

    @Test
    fun trimStopsAtTotal() {
        val p = MusicPlan.of(180 * s, 0, 20 * s)
        assertEquals(0 until 500, MusicTrim.keep(0L, 1024, 48000, p, 959_500L))
    }

    @Test
    fun trimNothingLeft() {
        val p = MusicPlan.of(180 * s, 0, 20 * s)
        assertTrue(MusicTrim.keep(0L, 1024, 48000, p, 960_000L).isEmpty())
    }
}
