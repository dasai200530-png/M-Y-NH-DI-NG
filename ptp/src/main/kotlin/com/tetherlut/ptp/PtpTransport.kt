package com.tetherlut.ptp

import java.io.Closeable
import java.io.IOException

/** Kênh byte tới máy ảnh (USB bulk + interrupt). Lỗi kết nối ném [TransportException]. */
interface PtpTransport : Closeable {
    fun write(bytes: ByteArray)

    /**
     * Trả về một mảnh dữ liệu không rỗng, tối đa [maxBytes] byte.
     * Khi hết thời gian chờ hoặc lỗi, PHẢI ném [TransportException]; không được trả về mảng rỗng.
     */
    fun read(maxBytes: Int, timeoutMs: Int): ByteArray

    /** Trả về `null` khi hết thời gian chờ mà không có event. */
    fun readEvent(timeoutMs: Int): ByteArray?
}

class TransportException(message: String) : IOException(message)

class PtpException(val responseCode: Int, val operation: Int) :
    Exception("Thao tác PTP 0x%04X trả về mã lỗi 0x%04X".format(operation, responseCode))
