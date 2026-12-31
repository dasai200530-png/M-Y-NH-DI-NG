package com.tetherlut.edit.render

import kotlin.test.Test
import kotlin.test.assertEquals

class ExportSizingTest {
    @Test
    fun sampleSizes() {
        assertEquals(1, ExportSizing.sampleSize(6000, 4000, 120_000_000))
        assertEquals(2, ExportSizing.sampleSize(16320, 12240, 50_000_000))
    }

    @Test
    fun maxPixels() {
        assertEquals(89_478_485L, ExportSizing.maxPixels(1L shl 30))
        assertEquals(120_000_000L, ExportSizing.maxPixels(100L shl 30))
    }
}
