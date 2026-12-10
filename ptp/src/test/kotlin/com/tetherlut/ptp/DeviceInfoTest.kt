package com.tetherlut.ptp

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DeviceInfoTest {
    private class W {
        val out = ByteArrayOutputStream()
        fun u16(v: Int) = apply { out.write(ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v.toShort()).array()) }
        fun u32(v: Int) = apply { out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()) }
        fun str(s: String) = apply {
            if (s.isEmpty()) { out.write(0); return@apply }
            out.write(s.length + 1)
            out.write(s.toByteArray(Charsets.UTF_16LE))
            out.write(byteArrayOf(0, 0))
        }
        fun arr(vararg v: Int) = apply { u32(v.size); v.forEach { u16(it) } }
        fun bytes() = out.toByteArray()
    }

    private fun sample() = W()
        .u16(100).u32(0x11).u16(100).str("sony.net/SDIO").u16(0)
        .arr(0x1001, 0x1002, 0x9201).arr(0xC201, 0x4002).arr(0xD215)
        .arr(0x3801).arr(0x3801, 0x3000)
        .str("Sony Corporation").str("ILCE-6400").str("2.00").str("SERIAL123")
        .bytes()

    @Test
    fun `parse DeviceInfo chuan`() {
        val info = parseDeviceInfo(sample())!!
        assertEquals("Sony Corporation", info.manufacturer)
        assertEquals("ILCE-6400", info.model)
        assertEquals("2.00", info.deviceVersion)
        assertEquals(listOf(0x1001, 0x1002, 0x9201), info.operationsSupported)
        assertEquals(listOf(0xC201, 0x4002), info.eventsSupported)
    }

    @Test
    fun `parse DeviceInfo cat cut tra null`() {
        assertNull(parseDeviceInfo(sample().copyOfRange(0, 20)))
    }

    @Test
    fun `logDeviceInfo ghi hang, model, firmware, ma hex va bo serial`() {
        val ft = FakeTransport()
        ft.enqueueData(0x1001, 1, sample()); ft.enqueueResponse(0x2001, 1)
        val logs = mutableListOf<String>()
        logDeviceInfo(PtpSession(ft, { }), { logs.add(it) })
        val all = logs.joinToString("\n")
        assertEquals(true, all.contains("Sony Corporation") && all.contains("ILCE-6400") && all.contains("2.00"), all)
        assertEquals(true, all.contains("9201") && all.contains("C201"), all)
        assertEquals(false, all.contains("SERIAL123"), all)
    }

    @Test
    fun `logDeviceInfo loi thi ghi log va tiep tuc`() {
        val logs = mutableListOf<String>()
        logDeviceInfo(PtpSession(FakeTransport(), { }), { logs.add(it) })
        assertEquals(true, logs.any { it.contains("GetDeviceInfo") })
    }
}
