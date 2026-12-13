package com.tetherlut.edit.qr

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class QrMatrixTest {

    private val url = "https://drive.google.com/drive/folders/1AbC-xyz_09"
    private val px = 4

    /** Vẽ ma trận thành ảnh đen/trắng, mỗi ô [px] điểm ảnh. */
    private fun render(m: QrMatrix): IntArray {
        val side = m.size * px
        val pixels = IntArray(side * side)
        for (y in 0 until side) for (x in 0 until side) {
            pixels[y * side + x] = if (m[x / px, y / px]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        return pixels
    }

    @Test
    fun `round trip decodes to the original text`() {
        val m = QrEncoder.encode(url)
        val side = m.size * px
        val source = RGBLuminanceSource(side, side, render(m))
        val result = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)))
        assertEquals(url, result.text)
    }

    @Test
    fun `quiet zone is white on all four sides`() {
        val quiet = 4
        val m = QrEncoder.encode(url, quietZone = quiet)
        for (i in 0 until m.size) {
            for (k in 0 until quiet) {
                assertFalse(m[i, k], "top margin at ($i,$k)")
                assertFalse(m[i, m.size - 1 - k], "bottom margin at ($i,${m.size - 1 - k})")
                assertFalse(m[k, i], "left margin at ($k,$i)")
                assertFalse(m[m.size - 1 - k, i], "right margin at (${m.size - 1 - k},$i)")
            }
        }
        // Mã thật nằm trong viền: ít nhất một ô đen ngoài viền.
        var hasDark = false
        for (y in quiet until m.size - quiet) for (x in quiet until m.size - quiet) if (m[x, y]) hasDark = true
        assertTrue(hasDark)
    }

    @Test
    fun `size grows with quiet zone`() {
        val a = QrEncoder.encode(url, quietZone = 0)
        val b = QrEncoder.encode(url, quietZone = 4)
        assertEquals(a.size + 8, b.size)
    }

    @Test
    fun `empty text is rejected`() {
        assertThrows(IllegalArgumentException::class.java) { QrEncoder.encode("") }
    }

    @Test
    fun `get out of range throws IndexOutOfBoundsException`() {
        val m = QrEncoder.encode(url)
        assertThrows(IndexOutOfBoundsException::class.java) { m[m.size, 0] }
        assertThrows(IndexOutOfBoundsException::class.java) { m[0, -1] }
    }
}
