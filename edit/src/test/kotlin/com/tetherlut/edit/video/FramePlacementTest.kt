package com.tetherlut.edit.video

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class FramePlacementTest {
    @Test
    fun cover() {
        val p = FramePlacement.place(4000, 6000, FitMode.COVER)
        assertEquals(PxRect(-115, 0, 1472, 2208), p.foreground)
        assertNull(p.backdrop)
        assertEquals(2208, FramePlacement.renderLongEdge(4000, 6000, FitMode.COVER))
    }

    @Test
    fun fitBlur() {
        val p = FramePlacement.place(6000, 4000, FitMode.FIT_BLUR)
        assertEquals(PxRect(81, 744, 1080, 720), p.foreground)
        assertEquals(PxRect(-1035, 0, 3312, 2208), p.backdrop)
        assertEquals(1080, FramePlacement.renderLongEdge(6000, 4000, FitMode.FIT_BLUR))
    }

    @Test
    fun longEdgeCappedAtOriginal() {
        assertEquals(1200, FramePlacement.renderLongEdge(800, 1200, FitMode.COVER))
    }
}
