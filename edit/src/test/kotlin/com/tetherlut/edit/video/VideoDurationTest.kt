package com.tetherlut.edit.video

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class VideoDurationTest {
    @Test
    fun defaults() {
        assertEquals(15000, VideoDuration.defaultMs(3, VideoStyle.NHE_NHANG))
        assertEquals(24000, VideoDuration.defaultMs(8, VideoStyle.NHE_NHANG))
        assertEquals(24000, VideoDuration.defaultMs(12, VideoStyle.SOI_DONG))
        assertEquals(30000, VideoDuration.defaultMs(20, VideoStyle.DIEN_ANH))
    }

    @Test
    fun clamp() {
        assertEquals(15000, VideoDuration.clampMs(14000))
        assertEquals(30000, VideoDuration.clampMs(31000))
        assertEquals(17000, VideoDuration.clampMs(17400))
        assertEquals(18000, VideoDuration.clampMs(17600))
    }

    @Test
    fun countProblems() {
        assertEquals("Chọn ít nhất 3 ảnh", VideoDuration.countProblem(2))
        assertEquals("Chọn tối đa 20 ảnh", VideoDuration.countProblem(21))
        assertNull(VideoDuration.countProblem(3))
    }

    @Test
    fun estimatedBytes() {
        assertEquals(30_480_000L, VideoSpec.estimatedBytes(30_000))
    }
}
