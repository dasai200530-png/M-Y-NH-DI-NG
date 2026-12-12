package com.tetherlut.edit.logo

import com.tetherlut.edit.store.LogoSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LogoLayoutTest {
    @Test
    fun bottomRightOnLandscape() {
        val r = LogoLayout.rect(6000, 4000, 1000, 500, LogoSettings())
        assertEquals(LogoRect(6000 - 120 - 720, 4000 - 120 - 360, 720, 360), r)
    }

    @Test
    fun veryTallLogoIsCappedAtHalfOfShortSide() {
        val r = LogoLayout.rect(6000, 4000, 100, 1000, LogoSettings())
        assertEquals(2000, r.h)
        assertEquals(200, r.w)
    }

    @Test
    fun centerOnPortrait() {
        val r = LogoLayout.rect(4000, 6000, 1000, 500, LogoSettings(position = LogoPosition.CENTER))
        assertEquals(LogoRect((4000 - 720) / 2, (6000 - 360) / 2, 720, 360), r)
    }

    @Test
    fun tinyImageKeepsFrameInside() {
        for (p in LogoPosition.entries) {
            val r = LogoLayout.rect(50, 50, 1000, 1000, LogoSettings(position = p, sizePct = 50, marginPct = 15))
            assertTrue(r.x >= 0 && r.y >= 0 && r.x + r.w <= 50 && r.y + r.h <= 50, "$p $r")
        }
    }

    @Test
    fun veryWideLogoStaysInside() {
        val r = LogoLayout.rect(300, 200, 5000, 10, LogoSettings(sizePct = 50, marginPct = 15))
        assertTrue(r.x >= 0 && r.x + r.w <= 300 && r.y >= 0 && r.y + r.h <= 200 && r.h >= 1)
    }

    @Test
    fun keyIsNullWhenOffOrNoFile() {
        assertNull(LogoLayout.key(LogoSettings(onSave = false, fileHash = "abc")))
        assertNull(LogoLayout.key(LogoSettings(onSave = true, fileHash = null)))
        assertEquals(
            "logo=abc,TOP_LEFT,10,50,2",
            LogoLayout.key(LogoSettings(true, true, LogoPosition.TOP_LEFT, 10, 50, 2, "abc")),
        )
    }
}
