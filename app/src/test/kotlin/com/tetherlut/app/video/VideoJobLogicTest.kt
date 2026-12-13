package com.tetherlut.app.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoJobLogicTest {
    @Test fun afterPrepareEnough() = assertNull(VideoJobLogic.afterPrepare(5, 2))

    @Test fun afterPrepareTooFew() =
        assertEquals("Chỉ dựng được 2 ảnh, cần ít nhất 3", VideoJobLogic.afterPrepare(4, 2))

    @Test fun spaceOk() = assertNull(VideoJobLogic.spaceProblem(200_000_000, 30_000))

    @Test fun spaceShort() =
        assertEquals("Bộ nhớ trống không đủ để dựng video", VideoJobLogic.spaceProblem(100_000_000, 30_000))
}
