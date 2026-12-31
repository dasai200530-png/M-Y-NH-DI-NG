package com.tetherlut.app.drive

import org.junit.Assert.assertEquals
import org.junit.Test

class DriveLineLogicTest {
    private fun line(
        signedIn: Boolean = true,
        needsReauth: Boolean = false,
        online: Boolean = true,
        auto: Boolean = true,
        pending: Int = 3,
        paused: String? = null,
    ) = DriveLineLogic.of(signedIn, needsReauth, online, auto, pending, paused)

    @Test
    fun uploadingOnlyWhenSignedInOnlineAndAutoOn() {
        assertEquals(DriveLine.Uploading(3), line())
        assertEquals(DriveLine.WaitingNetwork, line(online = false))
        assertEquals(DriveLine.AutoOff, line(auto = false))
        assertEquals(DriveLine.None, line(pending = 0))
        assertEquals(DriveLine.None, line(signedIn = false))
    }

    @Test
    fun reauthWinsAndStaysRegardlessOfPendingOrPause() {
        assertEquals(DriveLine.Reauth, line(signedIn = false, needsReauth = true, pending = 0))
        assertEquals(DriveLine.Reauth, line(signedIn = false, needsReauth = true, paused = "x", online = false))
    }

    @Test
    fun pausedReasonShownWhenSignedIn() {
        assertEquals(DriveLine.Paused("đầy"), line(paused = "đầy"))
    }
}
