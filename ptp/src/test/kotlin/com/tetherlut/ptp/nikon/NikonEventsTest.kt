package com.tetherlut.ptp.nikon

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NikonEventsTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test
    fun `CheckEvent hai ObjectAdded`() {
        val data = bytes(0x02, 0x00, 0x02, 0x40, 0x01, 0, 0, 0, 0x02, 0x40, 0x02, 0, 0, 0)
        assertEquals(
            listOf(PtpEvent(0x4002, listOf(1)), PtpEvent(0x4002, listOf(2))),
            parseNikonCheckEvent(data),
        )
    }

    @Test
    fun `CheckEvent count lon hon du lieu tra ve phan doc duoc`() {
        val data = bytes(0x05, 0x00, 0x02, 0x40, 0x01, 0, 0, 0, 0x02, 0x40, 0x02)
        assertEquals(listOf(PtpEvent(0x4002, listOf(1))), parseNikonCheckEvent(data))
    }

    @Test
    fun `CheckEvent du lieu cut hoac rong khong nem loi`() {
        assertTrue(parseNikonCheckEvent(ByteArray(0)).isEmpty())
        assertTrue(parseNikonCheckEvent(bytes(0x01)).isEmpty())
        assertTrue(parseNikonCheckEvent(bytes(0x01, 0x00, 0x02, 0x40, 0x01)).isEmpty())
    }

    private fun eventEx(count: Long, vararg events: Triple<Int, Int, List<Int>>): ByteArray {
        val size = 4 + events.sumOf { 4 + it.third.size * 4 }
        val b = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(count.toInt())
        for ((code, n, ps) in events) {
            b.putShort(code.toShort()).putShort(n.toShort())
            ps.forEach { b.putInt(it) }
        }
        return b.array()
    }

    @Test
    fun `EventEx mot ObjectAdded`() {
        val data = eventEx(1, Triple(0x4002, 1, listOf(7)))
        assertEquals(listOf(PtpEvent(0x4002, listOf(7))), parseNikonEventEx(data))
    }

    @Test
    fun `EventEx su kien nhieu tham so va khong tham so`() {
        val data = eventEx(2, Triple(0x4006, 0, emptyList()), Triple(0x4002, 2, listOf(7, 8)))
        assertEquals(
            listOf(PtpEvent(0x4006, emptyList()), PtpEvent(0x4002, listOf(7, 8))),
            parseNikonEventEx(data),
        )
    }

    @Test
    fun `EventEx count rat lon hon du lieu khong lap vo han`() {
        val data = eventEx(0xFFFFFFFFL, Triple(0x4002, 1, listOf(7)))
        assertEquals(listOf(PtpEvent(0x4002, listOf(7))), parseNikonEventEx(data))
    }

    @Test
    fun `EventEx cut giua tham so bo su kien do`() {
        val full = eventEx(2, Triple(0x4002, 1, listOf(7)), Triple(0x4002, 1, listOf(8)))
        assertEquals(listOf(PtpEvent(0x4002, listOf(7))), parseNikonEventEx(full.copyOf(full.size - 2)))
        assertTrue(parseNikonEventEx(ByteArray(0)).isEmpty())
        assertTrue(parseNikonEventEx(bytes(1, 0)).isEmpty())
    }

    @Test
    fun `EventEx so tham so khong lo lam tran`() {
        val data = eventEx(1, Triple(0x4002, 0xFFFF, emptyList()))
        assertTrue(parseNikonEventEx(data).isEmpty())
    }
}
