package com.tetherlut.ptp.canon

import com.tetherlut.ptp.CameraSetupException
import com.tetherlut.ptp.FakeTransport
import com.tetherlut.ptp.PtpSession
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CanonEosDriverTest {
    private class W {
        val out = ByteArrayOutputStream()
        fun u16(v: Int) = apply { out.write(ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v.toShort()).array()) }
        fun u32(v: Long) = apply { out.write(le32(v)) }
        fun str(s: String) = apply {
            if (s.isEmpty()) { out.write(0); return@apply }
            out.write(s.length + 1)
            out.write(s.toByteArray(Charsets.UTF_16LE))
            out.write(byteArrayOf(0, 0))
        }
        fun bytes() = out.toByteArray()
    }

    private fun objectInfo(name: String) = W()
        .u32(0x10001).u16(0x3801).u16(0).u32(1000)
        .u16(0x3801).u32(5000).u32(160).u32(120)
        .u32(6000).u32(4000).u32(24).u32(0).u16(0).u32(0).u32(1)
        .str(name).str("20261210T101500").str("").str("")
        .bytes()

    private val logs = mutableListOf<String>()
    private var now = 0L
    private val sleeps = mutableListOf<Long>()

    private fun newDriver(ft: FakeTransport) =
        CanonEosDriver(PtpSession(ft, { }), { now }, { logs.add(it) }, { sleeps.add(it) })

    private fun enqueueConnectOk(ft: FakeTransport) {
        ft.enqueueResponse(0x2001, 0)
        for (tid in 1..3) ft.enqueueResponse(0x2001, tid)
    }

    private fun enqueueGetEvent(ft: FakeTransport, tid: Int, payload: ByteArray) {
        ft.enqueueData(0x9116, tid, payload)
        ft.enqueueResponse(0x2001, tid)
    }

    @Test
    fun `connect gui dung trinh tu`() {
        val ft = FakeTransport()
        enqueueConnectOk(ft)
        newDriver(ft).connect()
        val sent = ft.writtenContainers()
        assertEquals(
            listOf(0x1002 to listOf(1), 0x9114 to listOf(1), 0x9115 to listOf(1), 0x9110 to emptyList()),
            sent.filter { it.type == com.tetherlut.ptp.ContainerType.COMMAND }.map { it.code to it.params },
        )
        val data = sent.single { it.type == com.tetherlut.ptp.ContainerType.DATA }
        assertEquals(0x9110, data.code)
        assertContentEquals(
            byteArrayOf(0x0C, 0, 0, 0, 0x1C, 0xD1.toByte(), 0, 0, 0x02, 0, 0, 0),
            data.payload,
        )
    }

    @Test
    fun `connect bi tu choi`() {
        val ft = FakeTransport()
        ft.enqueueResponse(0x2001, 0)
        ft.enqueueResponse(0x2019, 1)
        val e = assertFailsWith<CameraSetupException> { newDriver(ft).connect() }
        assertTrue(e.hintVi.contains("Wi-Fi"))
        assertTrue(e.cause != null)
    }

    @Test
    fun `0x9110 loi khong chan ket noi`() {
        val ft = FakeTransport()
        ft.enqueueResponse(0x2001, 0)
        ft.enqueueResponse(0x2001, 1)
        ft.enqueueResponse(0x2001, 2)
        ft.enqueueResponse(0x2005, 3)
        newDriver(ft).connect()
        assertTrue(logs.any { it.contains("0x9110") })
    }

    private fun connected(ft: FakeTransport): CanonEosDriver {
        enqueueConnectOk(ft)
        return newDriver(ft).also { it.connect() }
    }

    @Test
    fun `nhan JPEG + RAW`() {
        val ft = FakeTransport()
        val d = connected(ft)
        enqueueGetEvent(
            ft, 4,
            events(
                objectAddedRecord(0x90000001, 0x3801, 9_000_000, "IMG_1234.JPG"),
                objectAddedRecord(0x90000002, 0xB108, 30_000_000, "IMG_1234.CR3"),
            ),
        )
        d.waitForActivity(0)
        assertTrue(logs.any { it.contains("IMG_1234.JPG") && it.contains("0x90000001") })
        assertEquals(1, d.pendingImages())
        ft.enqueueData(0x1008, 5, objectInfo("IMG_1234.JPG"))
        ft.enqueueResponse(0x2001, 5)
        val jpeg = byteArrayOf(1, 2, 3, 4)
        ft.enqueueData(0x1009, 6, jpeg)
        ft.enqueueResponse(0x2001, 6)
        val img = d.downloadNext { _, _ -> }
        assertEquals("IMG_1234.JPG", img.fileName)
        assertEquals("IMG_1234.CR3", img.rawFileName)
        assertContentEquals(jpeg, img.bytes)
        assertEquals(6000, img.width)
        assertEquals(4000, img.height)
        val gets = ft.writtenContainers().filter { it.code == 0x1009 }
        assertEquals(listOf(listOf(0x90000001.toInt())), gets.map { it.params })
        assertEquals(0, d.pendingImages())
    }

    @Test
    fun `chi chup JPEG`() {
        val ft = FakeTransport()
        val d = connected(ft)
        enqueueGetEvent(ft, 4, events(objectAddedRecord(0x90000001, 0x3801, 9_000_000, "IMG_1234.JPG")))
        d.waitForActivity(0)
        assertEquals(0, d.pendingImages())
        now += 2001
        assertEquals(1, d.pendingImages())
        ft.enqueueData(0x1008, 5, objectInfo(""))
        ft.enqueueResponse(0x2001, 5)
        ft.enqueueData(0x1009, 6, byteArrayOf(9))
        ft.enqueueResponse(0x2001, 6)
        val img = d.downloadNext { _, _ -> }
        assertNull(img.rawFileName)
        assertEquals("IMG_1234.JPG", img.fileName)
    }

    @Test
    fun `waitForActivity cho theo buoc 100ms roi tra ve`() {
        val ft = FakeTransport()
        val d = connected(ft)
        enqueueGetEvent(ft, 4, events())
        enqueueGetEvent(ft, 5, events())
        enqueueGetEvent(ft, 6, events())
        enqueueGetEvent(ft, 7, events())
        d.waitForActivity(250)
        assertEquals(listOf(100L, 100L, 50L), sleeps)
        assertEquals(0, d.pendingImages())
    }

    @Test
    fun `bo qua file khong phai anh`() {
        val ft = FakeTransport()
        val d = connected(ft)
        enqueueGetEvent(ft, 4, events(objectAddedRecord(0x90000003, 0xB982, 5_000_000, "MVI_0001.MP4")))
        d.waitForActivity(0)
        now += 5000
        assertEquals(0, d.pendingImages())
    }
}
