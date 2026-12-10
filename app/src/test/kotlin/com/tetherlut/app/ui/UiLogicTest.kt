package com.tetherlut.app.ui

import com.tetherlut.ptp.CameraState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UiLogicTest {
    private val lost = "Mất kết nối máy ảnh – kiểm tra cáp và OTG"

    @Test
    fun `loi van hien sau khi Disconnected`() {
        val e = StickyError()
        assertNull(e.onState(CameraState.Disconnected))
        assertEquals(lost, e.onState(CameraState.Error(lost)))
        assertEquals(lost, e.onState(CameraState.Disconnected))
        assertEquals(lost, e.onState(CameraState.Connecting("Sony")))
    }

    @Test
    fun `ket noi thanh cong xoa loi`() {
        val e = StickyError()
        e.onState(CameraState.Error(lost))
        assertNull(e.onState(CameraState.Connected("Sony")))
        assertNull(e.onState(CameraState.Disconnected))
    }

    @Test
    fun `kich thuoc 0 thi dung bounds bitmap`() {
        assertEquals(6000 to 4000, resolveDimensions(0, 0, 6000, 4000))
        assertEquals(6000 to 4000, resolveDimensions(6000, 0, 6000, 4000))
        assertEquals(1920 to 1080, resolveDimensions(1920, 1080, 6000, 4000))
        assertEquals(0 to 0, resolveDimensions(0, 0, -1, -1))
    }
}
