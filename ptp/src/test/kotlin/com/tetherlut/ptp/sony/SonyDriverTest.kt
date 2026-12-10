package com.tetherlut.ptp.sony

import com.tetherlut.ptp.CameraSetupException
import com.tetherlut.ptp.CapturedImage
import com.tetherlut.ptp.FakeTransport
import com.tetherlut.ptp.PtpCodes
import com.tetherlut.ptp.PtpSession
import com.tetherlut.ptp.encode
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SonyDriverTest {
    private class W {
        val out = ByteArrayOutputStream()
        fun u8(v: Int) = apply { out.write(v) }
        fun u16(v: Int) = apply { out.write(ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v.toShort()).array()) }
        fun u32(v: Long) = apply { out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v.toInt()).array()) }
        fun u64(v: Long) = apply { out.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array()) }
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

    /** Descriptor uint16 với form enum (3 giá trị) hoặc không form. */
    private fun W.uint16Prop(code: Int, current: Int, enumForm: Boolean) = apply {
        u16(code).u16(4).u8(1).u8(1).u16(0).u16(current)
        if (enumForm) u8(2).u16(3).u16(1).u16(2).u16(3) else u8(0)
    }

    private fun allProps(d215: Int): ByteArray = W()
        .u64(3)
        .uint16Prop(0xD215, d215, enumForm = false)
        .uint16Prop(0x5001, 7, enumForm = true)
        .uint16Prop(0xD215, d215, enumForm = false)
        .bytes()

    private fun allPropsAfterEnum(d215: Int): ByteArray = W()
        .u64(2)
        .uint16Prop(0x5001, 7, enumForm = true)
        .uint16Prop(0xD215, d215, enumForm = false)
        .bytes()

    private fun newDriver(ft: FakeTransport) = SonyDriver(PtpSession(ft, { }))

    private fun enqueueConnectOk(ft: FakeTransport) {
        ft.enqueueResponse(0x2001, 0)
        for (tid in 1..4) ft.enqueueResponse(0x2001, tid)
    }

    @Test
    fun `connect gui dung trinh tu`() {
        val ft = FakeTransport()
        enqueueConnectOk(ft)
        newDriver(ft).connect()
        val sent = ft.writtenContainers().map { it.code to it.params }
        assertEquals(
            listOf(
                0x1002 to listOf(1),
                0x9201 to listOf(1, 0, 0),
                0x9201 to listOf(2, 0, 0),
                0x9202 to listOf(0xC8),
                0x9201 to listOf(3, 0, 0),
            ),
            sent,
        )
    }

    @Test
    fun `SDIO_Connect bi tu choi thi nem CameraSetupException`() {
        val ft = FakeTransport()
        ft.enqueueResponse(0x2001, 0)
        ft.enqueueResponse(0x2005, 1)
        val e = assertFailsWith<CameraSetupException> { newDriver(ft).connect() }
        assertTrue(e.hintVi.contains("PC Remote"))
    }

    @Test
    fun `Sony doi moi thu lai voi 0x12C`() {
        val ft = FakeTransport()
        ft.enqueueResponse(0x2001, 0)
        ft.enqueueResponse(0x2001, 1)
        ft.enqueueResponse(0x2001, 2)
        ft.enqueueResponse(0x2002, 3)
        ft.enqueueResponse(0x2001, 4)
        ft.enqueueResponse(0x2001, 5)
        newDriver(ft).connect()
        val sent = ft.writtenContainers().map { it.code to it.params }
        assertEquals(listOf(0x9202 to listOf(0xC8), 0x9202 to listOf(0x12C), 0x9201 to listOf(3, 0, 0)), sent.drop(3))
    }

    @Test
    fun `pendingImages doc tu 0xD215`() {
        val ft = FakeTransport()
        val d = newDriver(ft)
        val values = listOf(0x8001 to 1, 0x8003 to 3, 0x0000 to 0)
        values.forEachIndexed { i, (raw, _) ->
            ft.enqueueData(0x9209, i + 1, allProps(raw))
            ft.enqueueResponse(0x2001, i + 1)
        }
        values.forEach { (_, expected) -> assertEquals(expected, d.pendingImages()) }
    }

    @Test
    fun `pendingImages thieu property thi 0`() {
        val ft = FakeTransport()
        ft.enqueueData(0x9209, 1, W().u64(0).bytes())
        ft.enqueueResponse(0x2001, 1)
        assertEquals(0, newDriver(ft).pendingImages())
    }

    @Test
    fun `parseSonyAllProps bo qua dung do dai form enum`() {
        assertEquals(0x8002L, parseSonyAllProps(allPropsAfterEnum(0x8002))[0xD215])
        assertEquals(0x8002L, parseSonyAllProps(allProps(0x8002))[0xD215])
        assertEquals(7L, parseSonyAllProps(allProps(0x8002))[0x5001])
    }

    @Test
    fun `parseSonyAllProps khong nem loi khi cat cut`() {
        val full = allPropsAfterEnum(0x8002)
        val cut = full.copyOfRange(0, full.size - 6)
        val r = parseSonyAllProps(cut)
        assertEquals(7L, r[0x5001])
        assertEquals(null, r[0xD215])
        assertEquals(emptyMap(), parseSonyAllProps(ByteArray(3)))
    }

    @Test
    fun `downloadNext goi 0x1008 roi 0x1009`() {
        val ft = FakeTransport()
        val jpeg = ByteArray(5000) { (it * 7).toByte() }
        ft.enqueueData(0x1008, 1, objectInfo("DSC01234.JPG"))
        ft.enqueueResponse(0x2001, 1)
        ft.enqueueData(0x1009, 2, jpeg, chunkSize = 1500)
        ft.enqueueResponse(0x2001, 2)
        val img = newDriver(ft).downloadNext { _, _ -> }
        val handle = PtpCodes.SONY_LIVE_OBJECT_HANDLE
        assertEquals(listOf(0x1008 to listOf(handle), 0x1009 to listOf(handle)), ft.writtenContainers().map { it.code to it.params })
        assertEquals("DSC01234.JPG", img.fileName)
        assertEquals("DSC01234.ARW", img.rawFileName)
        assertContentEquals(jpeg, img.bytes)
        assertEquals(6000, img.width)
        assertEquals(4000, img.height)
    }

    @Test
    fun `ba anh cho thi tai du ba`() {
        val ft = FakeTransport()
        val d = newDriver(ft)
        val counts = listOf(0x8003, 0x8002, 0x8001, 0x0000)
        var tid = 1
        val names = mutableListOf<String>()
        val expectedNames = listOf("DSC00001.JPG", "DSC00002.JPG", "DSC00003.JPG")
        var next = 0
        fun pending(raw: Int): Int {
            ft.enqueueData(0x9209, tid, allProps(raw)); ft.enqueueResponse(0x2001, tid); tid++
            return d.pendingImages()
        }
        fun download(name: String): CapturedImage {
            ft.enqueueData(0x1008, tid, objectInfo(name)); ft.enqueueResponse(0x2001, tid); tid++
            ft.enqueueData(0x1009, tid, byteArrayOf(1, 2, 3)); ft.enqueueResponse(0x2001, tid); tid++
            return d.downloadNext { _, _ -> }
        }
        for (raw in counts) {
            val n = pending(raw)
            if (n > 0) names.add(download(expectedNames[next++]).fileName) else break
        }
        assertEquals(expectedNames, names)
        assertEquals(3, names.toSet().size)
        assertNotEquals(0, names.size)
    }

    private fun noD215(): ByteArray = W().u64(1).uint16Prop(0x5001, 7, enumForm = true).bytes()

    private fun objectAddedEvent() =
        com.tetherlut.ptp.PtpContainer(com.tetherlut.ptp.ContainerType.EVENT, 0xC201, 0, listOf(0xFFFFC001.toInt())).encode()

    @Test
    fun `thieu 0xD215 thi dung su kien 0xC201 va ghi log mot lan`() {
        val ft = FakeTransport()
        val logs = mutableListOf<String>()
        val d = SonyDriver(PtpSession(ft, { }), { logs.add(it) })
        ft.enqueueEvent(objectAddedEvent())
        d.waitForActivity(10)
        ft.enqueueData(0x9209, 1, noD215()); ft.enqueueResponse(0x2001, 1)
        assertEquals(1, d.pendingImages())
        ft.enqueueData(0x1008, 2, objectInfo("DSC00001.JPG")); ft.enqueueResponse(0x2001, 2)
        ft.enqueueData(0x1009, 3, byteArrayOf(1)); ft.enqueueResponse(0x2001, 3)
        d.downloadNext { _, _ -> }
        ft.enqueueData(0x9209, 4, noD215()); ft.enqueueResponse(0x2001, 4)
        assertEquals(0, d.pendingImages())
        assertEquals(1, logs.count { it.contains("0xD215") })
    }

    private fun W.typedProp(code: Int, type: Int, writeValue: W.() -> Unit) = apply {
        u16(code).u16(type).u8(1).u8(1)
        writeValue()
        writeValue()
        u8(0)
    }

    private fun pendingWithType(type: Int, raw: Int): Int {
        val ft = FakeTransport()
        val data = W().u64(1).typedProp(0xD215, type) { u16(raw) }.bytes()
        ft.enqueueData(0x9209, 1, data); ft.enqueueResponse(0x2001, 1)
        return newDriver(ft).pendingImages()
    }

    @Test
    fun `D215 kieu UINT16 (4) 0x8001 la 1 anh`() {
        assertEquals(1, pendingWithType(4, 0x8001))
    }

    @Test
    fun `D215 kieu INT16 (3) 0x8001 van la 1 anh nho mat na`() {
        assertEquals(1, pendingWithType(3, 0x8001))
    }

    @Test
    fun `kieu co dau INT8 va INT16 am duoc giai ma la so am, kieu khong dau thi khong`() {
        val data = W().u64(4)
            .typedProp(0x5001, 1) { u8(0xFF) }
            .typedProp(0x5002, 3) { u16(0xFFFE) }
            .typedProp(0x5003, 2) { u8(0xFF) }
            .typedProp(0x5004, 4) { u16(0xFFFE) }
            .bytes()
        val r = parseSonyAllProps(data)
        assertEquals(-1L, r[0x5001])
        assertEquals(-2L, r[0x5002])
        assertEquals(255L, r[0x5003])
        assertEquals(0xFFFEL, r[0x5004])
    }

    @Test
    fun `ghi log khi D215 doi va hex dump 0x9209 chi mot lan moi ket noi`() {
        val ft = FakeTransport()
        val logs = mutableListOf<String>()
        val d = SonyDriver(PtpSession(ft, { }), { logs.add(it) })
        listOf(0x0000, 0x0000, 0x8001).forEachIndexed { i, raw ->
            ft.enqueueData(0x9209, i + 1, allProps(raw)); ft.enqueueResponse(0x2001, i + 1)
            d.pendingImages()
        }
        assertEquals(2, logs.count { it.contains("D215=") }, logs.toString())
        assertTrue(logs.any { it.contains("D215=0x8001") })
        assertEquals(1, logs.count { it.contains("0x9209 hex") }, logs.toString())
    }

    @Test
    fun `hex dump 0x9209 bi cat o 4 KiB`() {
        val ft = FakeTransport()
        val logs = mutableListOf<String>()
        val d = SonyDriver(PtpSession(ft, { }), { logs.add(it) })
        ft.enqueueData(0x9209, 1, ByteArray(10_000)); ft.enqueueResponse(0x2001, 1)
        d.pendingImages()
        val line = logs.single { it.contains("0x9209 hex") }
        assertTrue(line.length < 4096 * 3 + 200, "len=${line.length}")
        assertTrue(line.contains("cắt"))
    }

    @Test
    fun `waitForActivity xa het cac event ngay sau event dau`() {
        val ft = FakeTransport()
        val d = newDriver(ft)
        repeat(3) { ft.enqueueEvent(objectAddedEvent()) }
        d.waitForActivity(10)
        ft.enqueueData(0x9209, 1, noD215()); ft.enqueueResponse(0x2001, 1)
        assertEquals(1, d.pendingImages())
        ft.enqueueData(0x1008, 2, objectInfo("A.JPG")); ft.enqueueResponse(0x2001, 2)
        ft.enqueueData(0x1009, 3, byteArrayOf(1)); ft.enqueueResponse(0x2001, 3)
        d.downloadNext { _, _ -> }
        ft.enqueueData(0x9209, 4, noD215()); ft.enqueueResponse(0x2001, 4)
        assertEquals(1, d.pendingImages())
    }

    @Test
    fun `CameraSetupException giu cause la PtpException`() {
        val ft = FakeTransport()
        ft.enqueueResponse(0x2001, 0)
        ft.enqueueResponse(0x2005, 1)
        val e = assertFailsWith<CameraSetupException> { newDriver(ft).connect() }
        assertTrue(e.cause is com.tetherlut.ptp.PtpException)
    }

    @Test
    fun `parseSonyAllProps bo qua range string va mang truoc 0xD215`() {
        val data = W().u64(4)
            // range uint16: min, max, step
            .u16(0x5002).u16(4).u8(1).u8(1).u16(0).u16(5).u8(1).u16(1).u16(9).u16(1)
            // string
            .u16(0x5003).u16(0xFFFF).u8(1).u8(1).str("ab").str("cd").u8(0)
            // array uint16 (3 phần tử)
            .u16(0x5004).u16(0x4004).u8(1).u8(1)
            .u32(3).u16(1).u16(2).u16(3).u32(3).u16(4).u16(5).u16(6).u8(0)
            .uint16Prop(0xD215, 0x8002, enumForm = false)
            .bytes()
        val r = parseSonyAllProps(data)
        assertEquals(5L, r[0x5002])
        assertEquals(0x8002L, r[0xD215])
    }

    @Test
    fun `waitForActivity tra ve khi het gio`() {
        newDriver(FakeTransport()).waitForActivity(10)
    }
}
