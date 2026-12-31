package com.tetherlut.app.ui

import com.tetherlut.app.ai.NetKind
import com.tetherlut.app.drive.DriveStatus
import com.tetherlut.app.ui.status.StatusStripLogic
import com.tetherlut.app.ui.status.Tone
import com.tetherlut.app.usb.UsbCameraConnector
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.PhotoSource
import com.tetherlut.edit.session.SavedInfo
import com.tetherlut.edit.session.Session
import com.tetherlut.ptp.CameraState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusStripLogicTest {
    @Test
    fun `chua cam may thi khong canh bao`() {
        val c = StatusStripLogic.camera(CameraState.Disconnected, UsbCameraConnector.NOT_FOUND_VI, null, false)
        assertEquals(Tone.IDLE, c.tone)
        assertNull(c.alert)
    }

    @Test
    fun `vua rut cap thi bao do va cho thu lai`() {
        val c = StatusStripLogic.camera(CameraState.Disconnected, null, null, wasConnected = true)
        assertEquals(Tone.ERROR, c.tone)
        assertEquals(StatusStripLogic.UNPLUGGED_VI, c.alert)
        assertTrue(c.canRetry)
    }

    @Test
    fun `dang ket noi va dang nhan anh`() {
        val ok = StatusStripLogic.camera(CameraState.Connected("Sony"), null, null, true)
        assertEquals("Sony", ok.label)
        assertEquals(Tone.OK, ok.tone)
        val rx = StatusStripLogic.camera(CameraState.Receiving("A.JPG", 50, 200), null, null, true)
        assertEquals("Đang nhận 25%", rx.label)
        assertNull(rx.alert)
    }

    @Test
    fun `cho quyen usb khong phai loi`() {
        val c = StatusStripLogic.camera(CameraState.Disconnected, UsbCameraConnector.PENDING_VI, null, false)
        assertEquals(Tone.WARN, c.tone)
        assertFalse(c.canRetry)
    }

    @Test
    fun `loi may anh`() {
        val c = StatusStripLogic.camera(CameraState.Error("Hết bộ nhớ"), null, null, true)
        assertEquals(Tone.ERROR, c.tone)
        assertEquals("Hết bộ nhớ", c.alert)
    }

    @Test
    fun `dem anh chua luu`() {
        fun p(id: String, saved: Boolean) = Photo(
            id, "$id.jpg", id, PhotoSource.CAMERA, 0, 0,
            saved = if (saved) SavedInfo("u", "k", 0) else null,
        )
        val s = Session("s", "K", 0, photos = listOf(p("a", false), p("b", true), p("c", false)).associateBy { it.id })
        assertEquals(2, StatusStripLogic.pendingPhotos(s))
        assertEquals(0, StatusStripLogic.pendingPhotos(null))
    }

    @Test
    fun `mang`() {
        assertEquals("4G", StatusStripLogic.network(true, NetKind.CELL).label)
        assertEquals("Wi-Fi", StatusStripLogic.network(true, NetKind.WIFI).label)
        assertEquals(Tone.ERROR, StatusStripLogic.network(false, NetKind.NONE).tone)
        assertEquals("Mạng yếu", StatusStripLogic.network(false, NetKind.WIFI).label)
    }

    @Test
    fun `drive`() {
        assertNull(StatusStripLogic.drive(DriveStatus(), signedIn = false))
        assertEquals("Drive xong", StatusStripLogic.drive(DriveStatus(), signedIn = true)?.label)
        assertEquals("Đang tải · 3", StatusStripLogic.drive(DriveStatus(pending = 3, uploading = "x"), true)?.label)
        assertEquals("Drive dừng · 2", StatusStripLogic.drive(DriveStatus(pending = 2, pausedReason = "mất mạng"), true)?.label)
        assertEquals("Chờ tải · 4", StatusStripLogic.drive(DriveStatus(pending = 4), true)?.label)
    }
}
