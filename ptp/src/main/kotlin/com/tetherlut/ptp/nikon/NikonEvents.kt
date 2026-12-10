package com.tetherlut.ptp.nikon

import java.nio.ByteBuffer
import java.nio.ByteOrder

data class PtpEvent(val code: Int, val params: List<Int>)

private fun le(data: ByteArray) = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)

/**
 * 0x90C7 CheckEvent: count u16, rồi count × (code u16, param u32).
 * Dữ liệu cụt hoặc count lớn hơn dữ liệu: trả phần đã đọc được, không ném lỗi.
 */
fun parseNikonCheckEvent(data: ByteArray): List<PtpEvent> {
    val buf = le(data)
    if (buf.remaining() < 2) return emptyList()
    val count = buf.getShort().toInt() and 0xFFFF
    val out = ArrayList<PtpEvent>()
    for (i in 0 until count) {
        if (buf.remaining() < 6) break
        val code = buf.getShort().toInt() and 0xFFFF
        out.add(PtpEvent(code, listOf(buf.getInt())))
    }
    return out
}

/**
 * 0x941C GetEventEx: count u32, rồi count × (code u16, số tham số u16, tham số u32…).
 * Sự kiện bị cụt giữa chừng bị bỏ; vòng lặp bị chặn bởi độ dài dữ liệu.
 */
fun parseNikonEventEx(data: ByteArray): List<PtpEvent> {
    val buf = le(data)
    if (buf.remaining() < 4) return emptyList()
    val count = buf.getInt().toLong() and 0xFFFFFFFFL
    val out = ArrayList<PtpEvent>()
    var i = 0L
    while (i < count) {
        if (buf.remaining() < 4) break
        val code = buf.getShort().toInt() and 0xFFFF
        val n = buf.getShort().toInt() and 0xFFFF
        if (buf.remaining() < n * 4) break
        out.add(PtpEvent(code, List(n) { buf.getInt() }))
        i++
    }
    return out
}
