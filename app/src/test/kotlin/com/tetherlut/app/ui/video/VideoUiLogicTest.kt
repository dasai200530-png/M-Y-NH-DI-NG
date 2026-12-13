package com.tetherlut.app.ui.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoUiLogicTest {
    @Test fun disabledReasons() {
        assertEquals("Chọn ít nhất 3 ảnh", VideoUiLogic.createDisabledReason(2, false, false))
        assertEquals("Đang dựng một video khác", VideoUiLogic.createDisabledReason(5, true, true))
        assertEquals("Đang đọc file nhạc…", VideoUiLogic.createDisabledReason(5, false, true))
        assertNull(VideoUiLogic.createDisabledReason(5, false, false))
        assertEquals("Đang kiểm tra dựng video", VideoUiLogic.createDisabledReason(5, false, false, true))
    }

    @Test fun toggleKeepsOrder() {
        assertEquals(listOf("b") to null, VideoUiLogic.toggle(listOf("a", "b"), "a"))
        assertEquals(listOf("a", "b", "c") to null, VideoUiLogic.toggle(listOf("a", "b"), "c"))
    }

    @Test fun toggleCapsAt20() {
        val keys = (1..20).map { "p:$it" }
        assertEquals(keys to "Chọn tối đa 20 ảnh", VideoUiLogic.toggle(keys, "x"))
    }

    @Test fun timeLabel() {
        assertEquals("1:05", VideoUiLogic.timeLabel(65_000))
        assertEquals("0:00", VideoUiLogic.timeLabel(0))
    }

    @Test fun maxMusicStart() {
        assertEquals(0L, VideoUiLogic.maxMusicStartMs(3_000))
        assertEquals(175_000L, VideoUiLogic.maxMusicStartMs(180_000))
    }

    @Test fun logoSwitch() {
        assertEquals(false to false, VideoUiLogic.logoSwitch(false, true))
        assertEquals(true to false, VideoUiLogic.logoSwitch(true, false))
        assertEquals(true to true, VideoUiLogic.logoSwitch(true, true))
    }
}
