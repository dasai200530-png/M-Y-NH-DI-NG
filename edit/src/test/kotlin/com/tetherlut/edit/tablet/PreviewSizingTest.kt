package com.tetherlut.edit.tablet

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PreviewSizingTest {

    @Test
    fun `sampleSize is largest power of two keeping long edge`() {
        assertEquals(2, PreviewSizing.sampleSize(6000, 4000, 2048))
        assertEquals(8, PreviewSizing.sampleSize(6000, 4000, 512))
        assertEquals(1, PreviewSizing.sampleSize(1000, 800, 2048))
        assertEquals(2, PreviewSizing.sampleSize(4096, 10, 2048))
        assertEquals(1, PreviewSizing.sampleSize(0, 0, 512))
    }

    @Test
    fun `fit scales down only and keeps each side at least 1`() {
        assertEquals(2048 to 1365, PreviewSizing.fit(6000, 4000, 2048))
        assertEquals(1365 to 2048, PreviewSizing.fit(4000, 6000, 2048))
        assertEquals(1000 to 800, PreviewSizing.fit(1000, 800, 2048))
        assertEquals(512 to 1, PreviewSizing.fit(5000, 1, 512))
    }

    @Test
    fun `fileName replaces colon`() {
        assertEquals("p_ab_123_l.jpg", PreviewSizing.fileName("p:ab", 123, PreviewSize.LARGE))
        assertEquals("c_x_7_s.jpg", PreviewSizing.fileName("c:x", 7, PreviewSize.SMALL))
    }

    @Test
    fun `isStale only for same key with another savedAt`() {
        assertTrue(PreviewSizing.isStale("p_ab_100_s.jpg", "p:ab", 123))
        assertFalse(PreviewSizing.isStale("p_ab_123_l.jpg", "p:ab", 123))
        assertFalse(PreviewSizing.isStale("p_abc_100_s.jpg", "p:ab", 123))
        assertFalse(PreviewSizing.isStale("p_ab_100_s.jpg.part", "p:ab", 123))
    }
}
