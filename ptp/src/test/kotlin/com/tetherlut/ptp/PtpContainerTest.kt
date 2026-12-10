package com.tetherlut.ptp

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class PtpContainerTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test
    fun `encode command OpenSession`() {
        val c = PtpContainer(ContainerType.COMMAND, 0x1002, 0, listOf(1))
        assertContentEquals(
            bytes(0x10, 0, 0, 0, 0x01, 0, 0x02, 0x10, 0, 0, 0, 0, 0x01, 0, 0, 0),
            c.encode(),
        )
    }

    @Test
    fun `decode response OK co 1 tham so`() {
        val b = bytes(0x10, 0, 0, 0, 0x03, 0, 0x01, 0x20, 0x05, 0, 0, 0, 0x2A, 0, 0, 0)
        val c = decodeContainer(b)
        assertEquals(ContainerType.RESPONSE, c.type)
        assertEquals(0x2001, c.code)
        assertEquals(5, c.transactionId)
        assertEquals(listOf(42), c.params)
        val h = decodeHeader(b)
        assertEquals(16, h.length)
    }

    @Test
    fun `decode data container giu payload`() {
        val b = bytes(0x0E, 0, 0, 0, 0x02, 0, 0x09, 0x10, 0x07, 0, 0, 0, 0xAA, 0xBB)
        val c = decodeContainer(b)
        assertEquals(ContainerType.DATA, c.type)
        assertContentEquals(bytes(0xAA, 0xBB), c.payload)
        assertEquals(emptyList(), c.params)
    }

    @Test
    fun `encode data container ghi payload`() {
        val c = PtpContainer(ContainerType.DATA, 0x1016, 3, payload = bytes(1, 2, 3))
        assertContentEquals(
            bytes(15, 0, 0, 0, 0x02, 0, 0x16, 0x10, 3, 0, 0, 0, 1, 2, 3),
            c.encode(),
        )
    }
}
