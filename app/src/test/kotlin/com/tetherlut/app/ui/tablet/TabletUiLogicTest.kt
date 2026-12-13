package com.tetherlut.app.ui.tablet

import com.tetherlut.app.tablet.TabletServerState
import com.tetherlut.edit.tablet.WifiQr
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TabletUiLogicTest {
    private val running = TabletServerState.Running("http://192.168.1.2:8765", "192.168.1.2", 8765)

    @Test fun ssidLimits() {
        assertNull(TabletUiLogic.ssidError(""))
        assertNull(TabletUiLogic.ssidError("a".repeat(32)))
        assertEquals("Tên Wi-Fi tối đa 32 byte", TabletUiLogic.ssidError("ấ".repeat(11)))
    }

    @Test fun passwordLimits() {
        val msg = "Mật khẩu Wi-Fi phải 8–63 ký tự"
        assertNull(TabletUiLogic.passwordError(""))
        assertNull(TabletUiLogic.passwordError("a".repeat(8)))
        assertNull(TabletUiLogic.passwordError("a".repeat(63)))
        assertEquals(msg, TabletUiLogic.passwordError("a".repeat(7)))
        assertEquals(msg, TabletUiLogic.passwordError("a".repeat(64)))
    }

    @Test fun wifiQrText() {
        assertNull(TabletUiLogic.wifiQrText("  ", "x"))
        assertEquals(WifiQr.payload("Quán", "matkhau123"), TabletUiLogic.wifiQrText("Quán", "matkhau123"))
        assertNull(TabletUiLogic.wifiQrText("ấ".repeat(11), "matkhau123"))
        // Mật khẩu chưa đọc xong (null) thì không được hiện QR mạng mở.
        assertNull(TabletUiLogic.wifiQrText("Quán", null))
        assertEquals(WifiQr.payload("Quán", ""), TabletUiLogic.wifiQrText("Quán", ""))
    }

    @Test fun statusLines() {
        assertEquals("Màn khách đang tắt", TabletUiLogic.statusLine(TabletServerState.Off, 0))
        assertEquals(
            "Chưa có mạng nội bộ – bật Điểm phát Wi-Fi hoặc nối Wi-Fi",
            TabletUiLogic.statusLine(TabletServerState.NoNetwork, 0),
        )
        assertEquals("Đang chờ máy tính bảng nối vào", TabletUiLogic.statusLine(running, 0))
        assertEquals("2 máy tính bảng đang nối", TabletUiLogic.statusLine(running, 2))
        assertEquals("X", TabletUiLogic.statusLine(TabletServerState.Failed("X"), 0))
    }

    @Test fun selectionLine() {
        assertNull(TabletUiLogic.selectionLine(0))
        assertEquals("Khách đang chọn 3 ảnh", TabletUiLogic.selectionLine(3))
    }
}
