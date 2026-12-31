package com.tetherlut.app.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoNotifLogicTest {
    @Test fun percents() {
        assertEquals(7, VideoNotifLogic.percent(VideoProgress.Preparing(3, 12)))
        assertEquals(62, VideoNotifLogic.percent(VideoProgress.Encoding(0.5f)))
        assertEquals(95, VideoNotifLogic.percent(VideoProgress.Saving))
    }

    @Test fun texts() {
        assertEquals("Đang chuẩn bị ảnh 3/12", VideoNotifLogic.text(VideoProgress.Preparing(3, 12)))
        assertEquals("Đang dựng video 62%", VideoNotifLogic.text(VideoProgress.Encoding(0.5f)))
        assertEquals("Đang lưu vào thư viện…", VideoNotifLogic.text(VideoProgress.Saving))
    }

    @Test fun shouldPost() {
        assertFalse(VideoNotifLogic.shouldPost(0, 400, 10, 11))
        assertTrue(VideoNotifLogic.shouldPost(0, 600, 10, 11))
        assertFalse(VideoNotifLogic.shouldPost(0, 600, 11, 11))
    }

    @Test fun filmProgressStartsFromZero() {
        assertEquals(0, VideoNotifLogic.percent(VideoProgress.Encoding(0f, wholeJob = true)))
        assertEquals(47, VideoNotifLogic.percent(VideoProgress.Encoding(0.5f, wholeJob = true)))
        assertEquals(95, VideoNotifLogic.percent(VideoProgress.Encoding(1f, wholeJob = true)))
        assertEquals(30, VideoNotifLogic.percent(VideoProgress.Encoding(0f)))
    }
}
