package com.tetherlut.app.remote

import android.view.Surface
import com.tetherlut.app.ui.remote.RemoteText
import com.tetherlut.edit.remote.CamStatus
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteAppLogicTest {
    @Test
    fun `huong may doi khi nghieng han va khong nhay o goc cheo`() {
        val up = Surface.ROTATION_0
        assertEquals(up, CameraTurn.next(up, -1)) // nằm phẳng trên bàn
        assertEquals(up, CameraTurn.next(up, 50))
        assertEquals(up, CameraTurn.next(up, 310))
        assertEquals(Surface.ROTATION_90, CameraTurn.next(up, 270))
        assertEquals(Surface.ROTATION_270, CameraTurn.next(up, 90))
        assertEquals(Surface.ROTATION_180, CameraTurn.next(up, 180))
        assertEquals(Surface.ROTATION_90, CameraTurn.next(Surface.ROTATION_90, 320)) // chưa hẳn đứng
        assertEquals(up, CameraTurn.next(Surface.ROTATION_90, 350))
    }

    /** Xoay điểm trên cảm biến theo kim đồng hồ [deg] độ phải ra đúng điểm đã chạm. */
    @Test
    fun `diem cham doi dung ve cam bien`() {
        for (deg in listOf(0, 90, 180, 270)) {
            var (x, y) = CameraTurn.toSensor(.2f, .7f, deg)
            repeat(deg / 90) {
                val nx = 1 - y
                y = x
                x = nx
            }
            assertEquals("$deg", .2f, x, 1e-6f)
            assertEquals("$deg", .7f, y, 1e-6f)
        }
    }

    @Test
    fun `ten tep tu may kia duoc lam sach`() {
        assertEquals("TetherLUT_20261231_235959.jpg", ShotNames.safe("TetherLUT_20261231_235959.jpg", "jpg"))
        assertEquals("passwd.jpg", ShotNames.safe("../../etc/passwd", "jpg"))
        assertEquals("b.mp4", ShotNames.safe("a\\b.exe", "mp4"))
        assertEquals("TetherLUT.jpg", ShotNames.safe("..", "jpg"))
        assertTrue(ShotNames.safe("a".repeat(500), "jpg").length < 70)
        assertEquals("20261231_010203", ShotNames.stamp(1_798_678_923_000, ZoneOffset.UTC))
    }

    @Test
    fun `chu tren man hinh`() {
        assertEquals("0:05", RemoteText.clock(5_900))
        assertEquals("1:02:05", RemoteText.clock(3_725_000))
        assertEquals(listOf(.6f, 1f, 2f, 5f), RemoteText.zoomStops(.6f, 10f))
        assertEquals(listOf(1f), RemoteText.zoomStops(1f, 1f))
        assertEquals(listOf("0.6×", "1×", "2.5×"), listOf(.6f, 1f, 2.5f).map(RemoteText::zoom))
        assertEquals(1f, RemoteText.activeStop(listOf(.6f, 1f, 2f), 1.7f))
        assertNull(RemoteText.warning(CamStatus(battery = 80, freeBytes = 5_000_000_000)))
        assertEquals("Máy quay sắp hết bộ nhớ (300 MB)", RemoteText.warning(CamStatus(battery = 5, freeBytes = 300_000_000)))
    }
}
