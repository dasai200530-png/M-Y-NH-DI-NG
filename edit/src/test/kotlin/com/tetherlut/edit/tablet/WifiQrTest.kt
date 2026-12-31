package com.tetherlut.edit.tablet

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.tetherlut.edit.qr.QrEncoder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class WifiQrTest {
    @Test
    fun `wpa payload`() {
        assertEquals("WIFI:T:WPA;S:TetherLUT;P:matkhau123;;", WifiQr.payload("TetherLUT", "matkhau123"))
    }

    @Test
    fun `special characters are escaped`() {
        assertEquals(
            "WIFI:T:WPA;S:Quán\\;Cà\\:phê;P:a\\\\b\\,\\\"c;;",
            WifiQr.payload("Quán;Cà:phê", "a\\b,\"c"),
        )
    }

    @Test
    fun `open network has no password`() {
        assertEquals("WIFI:T:nopass;S:Open;;", WifiQr.payload("Open", null))
        assertEquals("WIFI:T:nopass;S:Open;;", WifiQr.payload("Open", ""))
    }

    @Test
    fun `blank ssid is rejected`() {
        assertThrows(IllegalArgumentException::class.java) { WifiQr.payload("  ", "x") }
    }

    @Test
    fun `payload survives a qr round trip`() {
        val text = WifiQr.payload("Quán;Cà:phê", "a\\b,\"c")
        val m = QrEncoder.encode(text)
        val px = 4
        val side = m.size * px
        val pixels = IntArray(side * side)
        for (y in 0 until side) for (x in 0 until side) {
            pixels[y * side + x] = if (m[x / px, y / px]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        val source = RGBLuminanceSource(side, side, pixels)
        val result = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)))
        assertEquals(text, result.text)
    }
}
