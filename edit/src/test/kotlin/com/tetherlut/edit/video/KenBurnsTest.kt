package com.tetherlut.edit.video

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class KenBurnsTest {
    private val still = Motion(1f, 1f, .5f, .5f, .5f, .5f)

    @Test
    fun noZoomIsFullFrame() {
        assertEquals(NormRect(0f, 0f, 1f, 1f), KenBurns.crop(still, 0.3f, FitMode.COVER))
    }

    @Test
    fun centredZoom() {
        val r = KenBurns.crop(Motion(1.1f, 1.1f, .5f, .5f, .5f, .5f), 0f, FitMode.COVER)
        assertEquals(1f / 1.1f, r.right - r.left, 1e-5f)
        assertEquals(0.0454545f, r.left, 1e-5f)
    }

    @Test
    fun panIsClampedInCoverAndCentredInFitBlur() {
        val m = Motion(1.15f, 1.15f, 0f, .5f, 0f, .5f)
        assertEquals(0f, KenBurns.crop(m, 0f, FitMode.COVER).left, 0f)
        val r = KenBurns.crop(m, 0f, FitMode.FIT_BLUR)
        assertEquals(0.5f, (r.left + r.right) / 2, 1e-5f)
        assertEquals(0.5f, (r.top + r.bottom) / 2, 1e-5f)
    }

    @Test
    fun zoomIsLinear() {
        val r = KenBurns.crop(Motion(1f, 1.1f, .5f, .5f, .5f, .5f), 0.5f, FitMode.COVER)
        assertEquals(1f / 1.05f, r.right - r.left, 1e-5f)
    }

    @Test
    fun allStyleZoomsInRange() {
        for (s in VideoStyle.values()) for (m in s.motions) {
            assertTrue(m.zoomFrom >= 1f && m.zoomFrom <= VideoSpec.ZOOM_MARGIN)
            assertTrue(m.zoomTo >= 1f && m.zoomTo <= VideoSpec.ZOOM_MARGIN)
        }
    }

    @Test
    fun fitModeOf() {
        assertEquals(FitMode.COVER, FitMode.of(4000, 6000, false))
        assertEquals(FitMode.COVER, FitMode.of(1080, 1920, false))
        assertEquals(FitMode.COVER, FitMode.of(3000, 4000, false))
        assertEquals(FitMode.FIT_BLUR, FitMode.of(4000, 5000, false))
        assertEquals(FitMode.FIT_BLUR, FitMode.of(1000, 1000, false))
        assertEquals(FitMode.FIT_BLUR, FitMode.of(6000, 4000, false))
        assertEquals(FitMode.FIT_BLUR, FitMode.of(600, 1800, false))
        assertEquals(FitMode.FIT_BLUR, FitMode.of(1080, 1920, true))
    }
}
