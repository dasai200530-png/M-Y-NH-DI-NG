package com.tetherlut.ptp

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals

class ObjectInfoTest {
    private class W {
        val out = ByteArrayOutputStream()
        fun u16(v: Int) = apply { out.write(ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v.toShort()).array()) }
        fun u32(v: Long) = apply { out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v.toInt()).array()) }
        fun str(s: String) = apply {
            if (s.isEmpty()) { out.write(0); return@apply }
            out.write(s.length + 1)
            out.write(s.toByteArray(Charsets.UTF_16LE))
            out.write(byteArrayOf(0, 0))
        }
        fun bytes() = out.toByteArray()
    }

    private fun dataset(size: Long, fileName: String) = W()
        .u32(0x10001).u16(0x3801).u16(0).u32(size)
        .u16(0x3801).u32(5000).u32(160).u32(120)
        .u32(6000).u32(4000).u32(24).u32(0).u16(0).u32(0).u32(1)
        .str(fileName).str("20261210T101500").str("").str("")
        .bytes()

    @Test
    fun `parseObjectInfo doc ten file`() {
        val info = parseObjectInfo(dataset(11534336, "DSC01234.JPG"))
        assertEquals("DSC01234.JPG", info.fileName)
        assertEquals(6000, info.imageWidth)
        assertEquals(4000, info.imageHeight)
        assertEquals(11534336L, info.compressedSize)
        assertEquals(0x10001, info.storageId)
        assertEquals(0x3801, info.format)
        assertEquals("20261210T101500", info.captureDate)
    }

    @Test
    fun `compressedSize doc la so khong dau`() {
        val info = parseObjectInfo(dataset(0xF0000000L, "A.JPG"))
        assertEquals(4026531840L, info.compressedSize)
    }

    @Test
    fun `chuoi PTP rong`() {
        val info = parseObjectInfo(dataset(1, ""))
        assertEquals("", info.fileName)
    }
}
