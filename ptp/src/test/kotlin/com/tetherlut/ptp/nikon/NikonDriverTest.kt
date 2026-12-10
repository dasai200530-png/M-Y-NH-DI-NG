package com.tetherlut.ptp.nikon

import com.tetherlut.ptp.CameraSetupException
import com.tetherlut.ptp.ContainerType
import com.tetherlut.ptp.FakeTransport
import com.tetherlut.ptp.PtpContainer
import com.tetherlut.ptp.PtpException
import com.tetherlut.ptp.PtpSession
import com.tetherlut.ptp.encode
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NikonDriverTest {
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

    private fun objectInfo(name: String, format: Int = 0x3801) = W()
        .u32(0x10001).u16(format).u16(0).u32(1000)
        .u16(0x3801).u32(5000).u32(160).u32(120)
        .u32(6000).u32(4000).u32(24).u32(0).u16(0).u32(0).u32(1)
        .str(name).str("20261210T101500").str("").str("")
        .bytes()

    private val logs = mutableListOf<String>()
    private var now = 0L
    private val sleeps = mutableListOf<Long>()

    private fun newDriver(ft: FakeTransport) =
        NikonDriver(PtpSession(ft, { }), { now }, { logs.add(it) }, { sleeps.add(it) })

    private fun connected(ft: FakeTransport): NikonDriver {
        ft.enqueueResponse(0x2001, 0)
        ft.enqueueResponse(0x2001, 1)
        return newDriver(ft).also { it.connect() }
    }

    private fun checkEvent(vararg handles: Int): ByteArray {
        val b = ByteBuffer.allocate(2 + handles.size * 6).order(ByteOrder.LITTLE_ENDIAN)
        b.putShort(handles.size.toShort())
        handles.forEach { b.putShort(0x4002).putInt(it) }
        return b.array()
    }

    private fun enqueueCheckEvent(ft: FakeTransport, tid: Int, payload: ByteArray) {
        ft.enqueueData(0x90C7, tid, payload)
        ft.enqueueResponse(0x2001, tid)
    }

    private fun enqueueObjectInfo(ft: FakeTransport, tid: Int, name: String) {
        ft.enqueueData(0x1008, tid, objectInfo(name))
        ft.enqueueResponse(0x2001, tid)
    }

    private fun commands(ft: FakeTransport) =
        ft.writtenContainers().filter { it.type == ContainerType.COMMAND }

    @Test
    fun `connect dat RecordingMedia = 0`() {
        val ft = FakeTransport()
        connected(ft)
        val sent = ft.writtenContainers()
        assertEquals(
            listOf(0x1002 to listOf(1), 0x1016 to listOf(0xD10B)),
            sent.filter { it.type == ContainerType.COMMAND }.map { it.code to it.params },
        )
        val data = sent.single { it.type == ContainerType.DATA }
        assertEquals(0x1016, data.code)
        assertContentEquals(byteArrayOf(0), data.payload)
    }

    @Test
    fun `SetDevicePropValue loi khong chan ket noi`() {
        val ft = FakeTransport()
        ft.enqueueResponse(0x2001, 0)
        ft.enqueueResponse(0x2005, 1)
        newDriver(ft).connect()
        assertTrue(logs.any { it.contains("0xD10B") })
    }

    @Test
    fun `connect bi tu choi`() {
        val ft = FakeTransport()
        ft.enqueueResponse(0x2019, 0)
        val e = assertFailsWith<CameraSetupException> { newDriver(ft).connect() }
        assertTrue(e.hintVi.contains("MTP/PTP"))
        assertTrue(e.cause != null)
    }

    @Test
    fun `brand la Nikon`() {
        assertEquals("Nikon", newDriver(FakeTransport()).brand)
    }

    @Test
    fun `nhan JPEG + NEF`() {
        val ft = FakeTransport()
        val d = connected(ft)
        enqueueCheckEvent(ft, 2, checkEvent(1, 2))
        enqueueObjectInfo(ft, 3, "DSC_0001.JPG")
        enqueueObjectInfo(ft, 4, "DSC_0001.NEF")
        d.waitForActivity(0)
        assertTrue(logs.any { it.contains("DSC_0001.JPG") && it.contains("0x00000001") })
        assertEquals(1, d.pendingImages())
        val jpeg = byteArrayOf(1, 2, 3, 4)
        ft.enqueueData(0x1009, 5, jpeg)
        ft.enqueueResponse(0x2001, 5)
        val img = d.downloadNext { _, _ -> }
        assertEquals("DSC_0001.JPG", img.fileName)
        assertEquals("DSC_0001.NEF", img.rawFileName)
        assertContentEquals(jpeg, img.bytes)
        assertEquals(6000, img.width)
        assertEquals(4000, img.height)
        assertEquals("20261210T101500", img.captureDate)
        assertEquals(listOf(listOf(1)), commands(ft).filter { it.code == 0x1009 }.map { it.params })
        // GetObjectInfo chi hoi 1 lan moi handle
        assertEquals(listOf(listOf(1), listOf(2)), commands(ft).filter { it.code == 0x1008 }.map { it.params })
        assertEquals(0, d.pendingImages())
    }

    @Test
    fun `JPEG khong co RAW sau 2 giay`() {
        val ft = FakeTransport()
        val d = connected(ft)
        enqueueCheckEvent(ft, 2, checkEvent(1))
        enqueueObjectInfo(ft, 3, "DSC_0002.JPG")
        d.waitForActivity(0)
        assertEquals(0, d.pendingImages())
        now += 2500
        assertEquals(1, d.pendingImages())
        ft.enqueueData(0x1009, 4, byteArrayOf(9))
        ft.enqueueResponse(0x2001, 4)
        assertNull(d.downloadNext { _, _ -> }.rawFileName)
    }

    @Test
    fun `waitForActivity buoc ngu khi khong co su kien`() {
        val ft = FakeTransport()
        val d = connected(ft)
        enqueueCheckEvent(ft, 2, checkEvent())
        enqueueCheckEvent(ft, 3, checkEvent())
        enqueueCheckEvent(ft, 4, checkEvent())
        enqueueCheckEvent(ft, 5, checkEvent())
        d.waitForActivity(250)
        assertEquals(listOf(100L, 100L, 50L), sleeps)
    }

    @Test
    fun `may khong co 0x90C7 chuyen sang 0x941C va khong goi lai`() {
        val ft = FakeTransport()
        val d = connected(ft)
        ft.enqueueResponse(0x2005, 2) // 0x90C7
        ft.enqueueData(0x941C, 3, W().u32(1).u16(0x4002).u16(1).u32(5).bytes())
        ft.enqueueResponse(0x2001, 3)
        enqueueObjectInfo(ft, 4, "DSC_0003.JPG")
        d.waitForActivity(0)
        ft.enqueueData(0x941C, 5, W().u32(0).bytes())
        ft.enqueueResponse(0x2001, 5)
        d.waitForActivity(0)
        assertEquals(listOf(0x90C7, 0x941C, 0x1008, 0x941C), commands(ft).drop(2).map { it.code })
    }

    @Test
    fun `may khong co ca hai doc event chuan bang pollEvent`() {
        val ft = FakeTransport()
        val d = connected(ft)
        ft.enqueueResponse(0x2005, 2) // 0x90C7
        ft.enqueueResponse(0x2005, 3) // 0x941C
        ft.enqueueEvent(PtpContainer(ContainerType.EVENT, 0x4002, 0, listOf(7)).encode())
        enqueueObjectInfo(ft, 4, "DSC_0004.JPG")
        d.waitForActivity(0)
        assertTrue(logs.any { it.contains("DSC_0004.JPG") })
        d.waitForActivity(0)
        assertEquals(listOf(0x90C7, 0x941C, 0x1008), commands(ft).drop(2).map { it.code })
        now += 2500
        assertEquals(1, d.pendingImages())
    }

    @Test
    fun `che do event chuan pollEvent tra null ngay thi van ngu du thoi gian`() {
        val ft = FakeTransport()
        val d = connected(ft)
        ft.enqueueResponse(0x2005, 2) // 0x90C7
        ft.enqueueResponse(0x2005, 3) // 0x941C
        d.waitForActivity(250)
        assertEquals(listOf(100L, 100L, 50L), sleeps)
        sleeps.clear()
        d.waitForActivity(100)
        assertEquals(100L, sleeps.sum())
    }

    @Test
    fun `loi PTP khac 0x2005 lan truyen`() {
        val ft = FakeTransport()
        val d = connected(ft)
        ft.enqueueResponse(0x2002, 2)
        assertFailsWith<PtpException> { d.waitForActivity(0) }
    }

    @Test
    fun `doi tuong khac JPEG va RAW bi bo qua`() {
        val ft = FakeTransport()
        val d = connected(ft)
        enqueueCheckEvent(ft, 2, checkEvent(1))
        enqueueObjectInfo(ft, 3, "MOV_0001.MOV")
        d.waitForActivity(0)
        now += 5000
        assertEquals(0, d.pendingImages())
    }
}
