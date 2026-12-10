package com.tetherlut.ptp.canon

import com.tetherlut.ptp.PtpCodes
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class CanonObjectAdded(
    val handle: Int,
    val storageId: Int,
    val format: Int,
    val size: Long,
    val fileName: String,
)

private const val RECORD_HEADER = 8

/**
 * Đọc dữ liệu GetEvent (0x9116) của Canon EOS. Chỉ lấy ObjectAddedEx (0xC181) và ObjectAddedEx64 (0xC1A7);
 * dừng ở bản ghi type 0, bản ghi size < 8 hoặc vượt quá dữ liệu (không ném lỗi).
 */
fun parseCanonEvents(data: ByteArray): List<CanonObjectAdded> {
    val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
    val out = ArrayList<CanonObjectAdded>()
    var pos = 0
    while (pos + RECORD_HEADER <= data.size) {
        val size = buf.getInt(pos).toLong() and 0xFFFFFFFFL
        val type = buf.getInt(pos + 4)
        if (type == 0 || size < RECORD_HEADER || pos + size > data.size) break
        val end = pos + size.toInt()
        if (type == PtpCodes.CANON_EVENT_OBJECT_ADDED_EX || type == PtpCodes.CANON_EVENT_OBJECT_ADDED_EX64) {
            val is64 = type == PtpCodes.CANON_EVENT_OBJECT_ADDED_EX64
            val nameOffset = if (is64) 0x2C else 0x28
            if (size >= nameOffset) {
                val fileSize = if (is64) buf.getLong(pos + 0x1C) else buf.getInt(pos + 0x1C).toLong() and 0xFFFFFFFFL
                val nameStart = pos + nameOffset
                var nameEnd = nameStart
                while (nameEnd < end && data[nameEnd].toInt() != 0) nameEnd++
                out.add(
                    CanonObjectAdded(
                        handle = buf.getInt(pos + 0x08),
                        storageId = buf.getInt(pos + 0x0C),
                        format = buf.getShort(pos + 0x10).toInt() and 0xFFFF,
                        size = fileSize,
                        fileName = String(data, nameStart, nameEnd - nameStart, Charsets.US_ASCII),
                    ),
                )
            }
        }
        pos = end
    }
    return out
}
