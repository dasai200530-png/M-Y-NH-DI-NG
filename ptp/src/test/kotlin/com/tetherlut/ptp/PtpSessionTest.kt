package com.tetherlut.ptp

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PtpSessionTest {
    private val transport = FakeTransport()
    private val logs = mutableListOf<String>()
    private val session = PtpSession(transport) { logs.add(it) }

    @Test
    fun `open dung transactionId 0 va lenh sau do bat dau tu 1`() {
        transport.enqueueResponse(PtpCodes.RESPONSE_OK, 0)
        transport.enqueueResponse(PtpCodes.RESPONSE_OK, 1)
        session.open(7)
        session.command(0x1001)
        val sent = transport.writtenContainers()
        assertEquals(PtpCodes.OPEN_SESSION, sent[0].code)
        assertEquals(0, sent[0].transactionId)
        assertEquals(listOf(7), sent[0].params)
        assertEquals(1, sent[1].transactionId)
    }

    @Test
    fun `open chap nhan SessionAlreadyOpen`() {
        transport.enqueueResponse(PtpCodes.RESPONSE_SESSION_ALREADY_OPEN, 0)
        session.open()
    }

    @Test
    fun `SessionAlreadyOpen chi duoc chap nhan o open`() {
        transport.enqueueResponse(PtpCodes.RESPONSE_SESSION_ALREADY_OPEN, 1)
        assertFailsWith<PtpException> { session.command(0x1001) }
    }

    @Test
    fun `transactionId tang dan`() {
        transport.enqueueResponse(PtpCodes.RESPONSE_OK, 1)
        transport.enqueueResponse(PtpCodes.RESPONSE_OK, 2)
        session.command(0x1001)
        session.command(0x1001)
        assertEquals(listOf(1, 2), transport.writtenContainers().map { it.transactionId })
    }

    @Test
    fun `response khac OK nem PtpException`() {
        transport.enqueueResponse(0x2002, 1)
        val e = assertFailsWith<PtpException> { session.command(0x1009, listOf(5)) }
        assertEquals(0x2002, e.responseCode)
        assertEquals(0x1009, e.operation)
    }

    @Test
    fun `command tra ve params cua response`() {
        transport.enqueueResponse(PtpCodes.RESPONSE_OK, 1, listOf(11, 22))
        assertEquals(listOf(11, 22), session.command(0x1001).params)
    }

    @Test
    fun `data phase nhieu manh`() {
        val payload = ByteArray(12_000_000) { (it % 251).toByte() }
        transport.enqueueData(0x1009, 1, payload, chunkSize = 16384)
        transport.enqueueResponse(PtpCodes.RESPONSE_OK, 1)
        val progress = mutableListOf<Pair<Long, Long>>()
        val result = session.commandReadData(0x1009, listOf(1)) { done, total -> progress.add(done to total) }
        assertEquals(12_000_000, result.size)
        assertEquals(payload.last(), result.last())
        assertContentEquals(payload, result)
        assertEquals(12_000_000L to 12_000_000L, progress.last())
    }

    @Test
    fun `response cung manh voi cuoi data`() {
        val data = PtpContainer(ContainerType.DATA, 0x1009, 1, payload = ByteArray(100) { 3 }).encode()
        val resp = PtpContainer(ContainerType.RESPONSE, PtpCodes.RESPONSE_OK, 1).encode()
        transport.enqueueRead(data + resp)
        assertEquals(100, session.commandReadData(0x1009).size)
        session.let {
            transport.enqueueResponse(PtpCodes.RESPONSE_OK, 2)
            it.command(0x1001)
        }
    }

    @Test
    fun `header data bi cat giua van doc duoc`() {
        val data = PtpContainer(ContainerType.DATA, 0x1009, 1, payload = ByteArray(40) { 9 }).encode()
        transport.enqueueRead(data.copyOfRange(0, 5))
        transport.enqueueRead(data.copyOfRange(5, data.size))
        transport.enqueueResponse(PtpCodes.RESPONSE_OK, 1)
        assertEquals(40, session.commandReadData(0x1009).size)
    }

    @Test
    fun `khong co data phase va response OK tra mang rong`() {
        transport.enqueueResponse(PtpCodes.RESPONSE_OK, 1)
        assertEquals(0, session.commandReadData(0x1009).size)
    }

    @Test
    fun `response loi thay cho data nem PtpException`() {
        transport.enqueueResponse(0x2009, 1)
        val e = assertFailsWith<PtpException> { session.commandReadData(0x1008) }
        assertEquals(0x2009, e.responseCode)
    }

    @Test
    fun `length 0xFFFFFFFF bi tu choi`() {
        val data = PtpContainer(ContainerType.DATA, 0x1009, 1, payload = ByteArray(8)).encode()
        for (i in 0..3) data[i] = 0xFF.toByte()
        transport.enqueueRead(data)
        val e = assertFailsWith<TransportException> { session.commandReadData(0x1009) }
        assertTrue(e.message!!.isNotBlank())
    }

    @Test
    fun `length nho hon 12 bi tu choi`() {
        val data = PtpContainer(ContainerType.DATA, 0x1009, 1, payload = ByteArray(8)).encode()
        data[0] = 4
        data[1] = 0
        data[2] = 0
        data[3] = 0
        transport.enqueueRead(data)
        assertFailsWith<TransportException> { session.commandReadData(0x1009) }
    }

    @Test
    fun `commandWriteData ghi COMMAND roi DATA cung transactionId`() {
        transport.enqueueResponse(PtpCodes.RESPONSE_OK, 1)
        val data = ByteArray(10) { it.toByte() }
        session.commandWriteData(0x9110, listOf(0xD1B0), data)
        val sent = transport.writtenContainers()
        assertEquals(2, sent.size)
        assertEquals(ContainerType.COMMAND, sent[0].type)
        assertEquals(ContainerType.DATA, sent[1].type)
        assertEquals(sent[0].transactionId, sent[1].transactionId)
        assertEquals(0x9110, sent[1].code)
        assertEquals(12 + 10, transport.writes[1].size)
        assertContentEquals(data, sent[1].payload)
    }

    @Test
    fun `moi lenh duoc ghi log voi ma hex`() {
        transport.enqueueResponse(PtpCodes.RESPONSE_OK, 1)
        session.command(0x1009)
        assertTrue(logs.any { it.contains("0x1009") }, logs.toString())
    }

    @Test
    fun `TransportException duoc nem nguyen ven giua data phase`() {
        transport.enqueueData(0x1009, 1, ByteArray(100_000), chunkSize = 16384)
        transport.throwAtRead = 3
        assertFailsWith<TransportException> { session.commandReadData(0x1009) }
    }

    @Test
    fun `pollEvent giai ma event va tra null khi het`() {
        transport.enqueueEvent(PtpContainer(ContainerType.EVENT, 0xC204, 0, listOf(42)).encode())
        val ev = session.pollEvent(10)!!
        assertEquals(0xC204, ev.code)
        assertEquals(listOf(42), ev.params)
        assertNull(session.pollEvent(10))
    }

    @Test
    fun `pollEvent ghi log ma va tham so event dang hex`() {
        transport.enqueueEvent(PtpContainer(ContainerType.EVENT, 0xC201, 0, listOf(0xFFFFC001.toInt())).encode())
        session.pollEvent(10)
        assertTrue(logs.any { it.contains("0xC201") && it.contains("FFFFC001", ignoreCase = true) }, logs.toString())
    }

    @Test
    fun `event hong khong lam chet phien - tra null va ghi hex`() {
        transport.enqueueEvent(byteArrayOf(1, 2, 3))
        assertNull(session.pollEvent(10))
        assertTrue(logs.any { it.contains("01 02 03") }, logs.toString())
        transport.enqueueEvent(PtpContainer(ContainerType.EVENT, 0xC204, 0, listOf(42)).encode())
        assertEquals(0xC204, session.pollEvent(10)!!.code)
    }

    @Test
    fun `response sai transactionId bi tu choi`() {
        transport.enqueueResponse(PtpCodes.RESPONSE_OK, 99)
        assertFailsWith<TransportException> { session.command(0x1001) }
    }

    @Test
    fun `open kiem tra transactionId 0`() {
        transport.enqueueResponse(PtpCodes.RESPONSE_OK, 5)
        assertFailsWith<TransportException> { session.open() }
    }

    @Test
    fun `data sai transactionId bi tu choi`() {
        transport.enqueueData(0x1009, 42, ByteArray(10))
        transport.enqueueResponse(PtpCodes.RESPONSE_OK, 1)
        assertFailsWith<TransportException> { session.commandReadData(0x1009) }
    }

    @Test
    fun `byte du bi bo duoc ghi log`() {
        val data = PtpContainer(ContainerType.DATA, 0x1009, 1, payload = ByteArray(4)).encode()
        val resp = PtpContainer(ContainerType.RESPONSE, PtpCodes.RESPONSE_OK, 1).encode()
        transport.enqueueRead(data + resp + byteArrayOf(1, 2, 3))
        session.commandReadData(0x1009)
        transport.enqueueResponse(PtpCodes.RESPONSE_OK, 2)
        session.command(0x1001)
        assertTrue(logs.any { it.contains("3 byte dư") }, logs.toString())
    }

    @Test
    fun `manh rong bi coi la loi transport`() {
        transport.enqueueRead(ByteArray(0))
        assertFailsWith<TransportException> { session.command(0x1001) }
    }

    @Test
    fun `close dong transport`() {
        session.close()
        assertTrue(transport.closed)
    }
}
