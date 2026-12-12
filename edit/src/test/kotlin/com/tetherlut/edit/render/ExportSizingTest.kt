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
    fun sampleForMaxEdgeKeepsDecodedEdgeWithinCap() {
        assertEquals(1, ExportSizing.sampleForMaxEdge(4096, 3000, 4096))
        assertEquals(2, ExportSizing.sampleForMaxEdge(4097, 3000, 4096))
        // 8191 từng được giải mã nguyên cỡ (8191/2 < 4096): phải thu nhỏ 2 lần.
        assertEquals(2, ExportSizing.sampleForMaxEdge(8191, 100, 4096))
        assertEquals(2, ExportSizing.sampleForMaxEdge(8192, 100, 4096))
        assertEquals(4, ExportSizing.sampleForMaxEdge(8193, 6000, 4096))
        assertEquals(1, ExportSizing.sampleForMaxEdge(100, 8000, 8000))
    }

    @Test
    fun maxPixels() {
        assertEquals(89_478_485L, ExportSizing.maxPixels(1L shl 30))
        assertEquals(120_000_000L, ExportSizing.maxPixels(100L shl 30))
    }
}
