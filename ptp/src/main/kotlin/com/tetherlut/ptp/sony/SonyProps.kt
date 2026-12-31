package com.tetherlut.ptp.sony

import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.nio.ByteOrder

private class Stop : Exception()

private fun typeSize(type: Int): Int = when (type) {
    1, 2 -> 1
    3, 4 -> 2
    5, 6 -> 4
    7, 8 -> 8
    else -> -1
}

private fun ByteBuffer.value(type: Int): Long {
    if (type != 0xFFFF && type and 0x4000 != 0) {
        val n = getInt().toLong() and 0xFFFFFFFFL
        val size = typeSize(type and 0x3FFF)
        if (size <= 0 || n * size > remaining()) throw Stop()
        position(position() + (n * size).toInt())
        return 0
    }
    return when (type) {
        // ISO 15740: 1=INT8 2=UINT8 3=INT16 4=UINT16 5=INT32 6=UINT32 7=INT64 8=UINT64.
        1 -> get().toLong()
        2 -> get().toLong() and 0xFF
        3 -> getShort().toLong()
        4 -> getShort().toLong() and 0xFFFF
        5 -> getInt().toLong()
        6 -> getInt().toLong() and 0xFFFFFFFFL
        7, 8 -> getLong()
        0xFFFF -> {
            val chars = get().toInt() and 0xFF
            if (chars * 2 > remaining()) throw Stop()
            position(position() + chars * 2)
            0
        }
        else -> throw Stop()
    }
}

/** Giải mã kết quả 0x9209: giá trị hiện tại của từng property (uint là không dấu). Không ném lỗi. */
fun parseSonyAllProps(data: ByteArray): Map<Int, Long> {
    val result = LinkedHashMap<Int, Long>()
    try {
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val count = buf.getLong()
        var i = 0L
        while (i < count) {
            val code = buf.getShort().toInt() and 0xFFFF
            val type = buf.getShort().toInt() and 0xFFFF
            buf.get() // getset
            buf.get() // isenabled
            buf.value(type) // default
            val current = buf.value(type)
            when (buf.get().toInt() and 0xFF) {
                0 -> {}
                1 -> { buf.value(type); buf.value(type); buf.value(type) }
                2 -> {
                    val n = buf.getShort().toInt() and 0xFFFF
                    repeat(n) { buf.value(type) }
                }
                else -> throw Stop()
            }
            result[code] = current
            i++
        }
    } catch (_: Stop) {
    } catch (_: BufferUnderflowException) {
    }
    return result
}

/**
 * Lấy JPEG trong gói khung hình trực tiếp: 4 byte đầu là vị trí ảnh, 4 byte sau là cỡ ảnh. Không tin được phần đầu thì tự
 * tìm chỗ JPEG bắt đầu. null khi không có ảnh.
 */
fun sonyLiveJpeg(data: ByteArray): ByteArray? {
    if (data.size < 8) return null
    fun jpegAt(i: Int) = i >= 0 && i + 2 < data.size && data[i] == 0xFF.toByte() && data[i + 1] == 0xD8.toByte() && data[i + 2] == 0xFF.toByte()
    val head = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
    val offset = head.getInt(0)
    val size = head.getInt(4)
    if (jpegAt(offset)) {
        val end = if (size > 0 && size <= data.size - offset) offset + size else data.size
        return data.copyOfRange(offset, end)
    }
    val start = (0 until data.size - 2).firstOrNull(::jpegAt) ?: return null
    return data.copyOfRange(start, data.size)
}
