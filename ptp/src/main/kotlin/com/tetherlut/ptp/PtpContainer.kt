package com.tetherlut.ptp

import java.nio.ByteBuffer
import java.nio.ByteOrder

const val PTP_HEADER_SIZE = 12

enum class ContainerType(val code: Int) {
    COMMAND(1), DATA(2), RESPONSE(3), EVENT(4);

    companion object {
        fun fromCode(code: Int): ContainerType =
            entries.firstOrNull { it.code == code }
                ?: throw IllegalArgumentException("Loại container PTP không hợp lệ: $code")
    }
}

data class PtpHeader(val length: Int, val type: ContainerType, val code: Int, val transactionId: Int)

data class PtpContainer(
    val type: ContainerType,
    val code: Int,
    val transactionId: Int,
    val params: List<Int> = emptyList(),
    val payload: ByteArray = ByteArray(0),
) {
    override fun equals(other: Any?): Boolean =
        other is PtpContainer && type == other.type && code == other.code &&
            transactionId == other.transactionId && params == other.params &&
            payload.contentEquals(other.payload)

    override fun hashCode(): Int {
        var h = type.hashCode()
        h = 31 * h + code
        h = 31 * h + transactionId
        h = 31 * h + params.hashCode()
        h = 31 * h + payload.contentHashCode()
        return h
    }

    override fun toString(): String =
        "PtpContainer(type=$type, code=0x${code.toString(16)}, transactionId=$transactionId, " +
            "params=$params, payload=${payload.size} bytes)"
}

fun PtpContainer.encode(): ByteArray {
    val length = PTP_HEADER_SIZE + params.size * 4 + payload.size
    val buf = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN)
    buf.putInt(length)
    buf.putShort(type.code.toShort())
    buf.putShort(code.toShort())
    buf.putInt(transactionId)
    params.forEach { buf.putInt(it) }
    buf.put(payload)
    return buf.array()
}

fun decodeHeader(bytes: ByteArray): PtpHeader {
    require(bytes.size >= PTP_HEADER_SIZE) { "Header PTP cần ít nhất $PTP_HEADER_SIZE byte, nhận ${bytes.size}" }
    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    return PtpHeader(
        length = buf.getInt(0),
        type = ContainerType.fromCode(buf.getShort(4).toInt() and 0xFFFF),
        code = buf.getShort(6).toInt() and 0xFFFF,
        transactionId = buf.getInt(8),
    )
}

/**
 * Giải mã một container hoàn chỉnh. DATA: phần sau header là payload.
 * Các loại khác: phần sau header là các tham số u32 (tối đa 5).
 */
fun decodeContainer(bytes: ByteArray): PtpContainer {
    val h = decodeHeader(bytes)
    val end = if (h.length in PTP_HEADER_SIZE..bytes.size) h.length else bytes.size
    if (h.type == ContainerType.DATA) {
        return PtpContainer(h.type, h.code, h.transactionId, payload = bytes.copyOfRange(PTP_HEADER_SIZE, end))
    }
    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val count = minOf((end - PTP_HEADER_SIZE) / 4, 5)
    val params = List(count) { buf.getInt(PTP_HEADER_SIZE + it * 4) }
    return PtpContainer(h.type, h.code, h.transactionId, params)
}
