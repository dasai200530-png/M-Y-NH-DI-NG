package com.tetherlut.app.ui.editor

import com.tetherlut.app.beauty.BackgroundSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiUiBackgroundCloudTest {
    @Test
    fun tickIsConsumedWhenABackgroundRunStarts() {
        val started = AiUi(bgCloud = true).backgroundStarted()
        assertFalse(started.bgCloud)
        assertEquals(AiRun.BACKGROUND, started.running)
        assertEquals(BgPhase.PERSON, started.bgPhase)
    }

    @Test
    fun freshStateAfterPhotoChangeIsUnticked() {
        // EditorViewModel.go() rebuilds AiUi(); the default must be unticked.
        assertFalse(AiUi().bgCloud)
    }

    @Test
    fun sampleKeepsDecodedSizeBetweenOneAndTwoTimesTheNeed() {
        assertEquals(1, BackgroundSources.sampleFor(1.5f)) // source smaller than the patch: no subsampling
        assertEquals(1, BackgroundSources.sampleFor(0.6f))
        assertEquals(2, BackgroundSources.sampleFor(0.5f))
        assertEquals(2, BackgroundSources.sampleFor(0.26f))
        assertEquals(4, BackgroundSources.sampleFor(4096f / 24_000f)) // ~200 MP source: 6000 px >= 4096
        // cover = need / source size; decoded / need = 1 / (cover * sample) must be in [1, 2).
        for (cover in listOf(0.9f, 0.45f, 0.2f, 0.07f, 0.01f)) {
            val ratio = 1f / (cover * BackgroundSources.sampleFor(cover))
            assertTrue("cover=$cover ratio=$ratio", ratio >= 1f && ratio < 2f || cover > 0.5f)
        }
    }
}
