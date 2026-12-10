package com.tetherlut.ptp

import java.nio.ByteBuffer
import java.nio.ByteOrder

data class ObjectInfo(
    val storageId: Int,
    val format: Int,
    val compressedSize: Long,
    val imageWidth: Int,
    val imageHeight: Int,
    val fileName: String,
    val captureDate: String,
)

/** Đọc chuỗi PTP: 1 byte số ký tự (gồm null kết thúc) + UTF-16LE. Trả về chuỗi không có null. */
internal fun ByteBuffer.readPtpString(): String {
    val numChars = get().toInt() and 0xFF
    if (numChars == 0) return ""
    val raw = ByteArray(numChars * 2)
    get(raw)
    return String(raw, Charsets.UTF_16LE).trimEnd('\u0000')
}

fun parseObjectInfo(data: ByteArray): ObjectInfo {
    val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
    val storageId = buf.getInt()
    val format = buf.getShort().toInt() and 0xFFFF
    buf.getShort() // ProtectionStatus
    val compressedSize = buf.getInt().toLong() and 0xFFFFFFFFL
    buf.getShort() // ThumbFormat
    buf.getInt() // ThumbCompressedSize
    buf.getInt() // ThumbPixWidth
    buf.getInt() // ThumbPixHeight
    val width = buf.getInt()
    val height = buf.getInt()
    buf.getInt() // ImageBitDepth
    buf.getInt() // ParentObject
    buf.getShort() // AssociationType
    buf.getInt() // AssociationDesc
    buf.getInt() // SequenceNumber
    val fileName = buf.readPtpString()
    val captureDate = buf.readPtpString()
    return ObjectInfo(storageId, format, compressedSize, width, height, fileName, captureDate)
}
