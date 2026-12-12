package com.tetherlut.app.media

import org.junit.Assert.assertEquals
import org.junit.Test

class LumaDecoderTest {
    @Test fun scalesLongEdgeDownToMax() {
        assertEquals(1024 to 768, LumaDecoder.targetSize(2047, 1535, 1024))
        assertEquals(575 to 1024, LumaDecoder.targetSize(1150, 2047, 1024))
    }

    @Test fun keepsSmallerOrEqualImages() {
        assertEquals(1024 to 512, LumaDecoder.targetSize(1024, 512, 1024))
        assertEquals(640 to 480, LumaDecoder.targetSize(640, 480, 1024))
    }

    @Test fun neverReturnsZeroEdge() {
        assertEquals(1024 to 1, LumaDecoder.targetSize(5000, 2, 1024))
    }
}
