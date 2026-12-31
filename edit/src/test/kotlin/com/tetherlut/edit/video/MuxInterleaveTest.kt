package com.tetherlut.edit.video

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MuxInterleaveTest {
    private val pts = longArrayOf(0, 21333, 42666, 64000)

    @Test
    fun batches() {
        assertEquals(3, MuxInterleave.nextBatchEnd(pts, 0, 42666))
        assertEquals(3, MuxInterleave.nextBatchEnd(pts, 3, 50000))
        assertEquals(4, MuxInterleave.nextBatchEnd(pts, 0, Long.MAX_VALUE))
    }
}
