package com.tetherlut.app.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import com.tetherlut.ptp.PtpLogger
import com.tetherlut.ptp.PtpTransport
import com.tetherlut.ptp.TransportException

/** PTP qua USB: bulk OUT/IN để gửi lệnh và nhận dữ liệu, interrupt IN để nhận event. */
class UsbPtpTransport(
    private val connection: UsbDeviceConnection,
    private val iface: UsbInterface,
    private val logger: PtpLogger? = null,
) : PtpTransport {
    val bulkIn: UsbEndpoint
    val bulkOut: UsbEndpoint
    val interruptIn: UsbEndpoint?

    init {
        var bi: UsbEndpoint? = null
        var bo: UsbEndpoint? = null
        var ii: UsbEndpoint? = null
        for (i in 0 until iface.endpointCount) {
            val ep = iface.getEndpoint(i)
            when {
                ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK && ep.direction == UsbConstants.USB_DIR_IN -> bi = bi ?: ep
                ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK && ep.direction == UsbConstants.USB_DIR_OUT -> bo = bo ?: ep
                ep.type == UsbConstants.USB_ENDPOINT_XFER_INT && ep.direction == UsbConstants.USB_DIR_IN -> ii = ii ?: ep
            }
        }
        bulkIn = bi ?: throw TransportException("Interface PTP không có endpoint bulk IN")
        bulkOut = bo ?: throw TransportException("Interface PTP không có endpoint bulk OUT")
        interruptIn = ii
    }

    @Volatile private var closed = false
    private val eventBuffer = ByteArray(EVENT_BUFFER_SIZE)

    /** Dùng lại giữa các lần đọc: khung hình trực tiếp đọc cả trăm lần mỗi giây. Phiên PTP chỉ đọc từ một luồng. */
    private var readBuffer = ByteArray(0)

    override fun write(bytes: ByteArray) {
        var offset = 0
        while (offset < bytes.size) {
            if (closed) throw TransportException("Transport đã đóng")
            val n = connection.bulkTransfer(bulkOut, bytes, offset, bytes.size - offset, WRITE_TIMEOUT_MS)
            if (n <= 0) throw TransportException("Ghi USB thất bại (bulkTransfer=$n, đã gửi $offset/${bytes.size})")
            offset += n
        }
    }

    override fun read(maxBytes: Int, timeoutMs: Int): ByteArray {
        if (closed) throw TransportException("Transport đã đóng")
        if (readBuffer.size < maxBytes) readBuffer = ByteArray(maxBytes)
        val buf = readBuffer
        var n = connection.bulkTransfer(bulkIn, buf, 0, maxBytes, timeoutMs)
        if (n == 0) {
            // Gói rỗng (ZLP) sau container có độ dài chia hết cho kích thước gói: đọc lại một lần.
            logger?.log("USB: nhận gói rỗng (ZLP), đọc lại")
            n = connection.bulkTransfer(bulkIn, buf, 0, maxBytes, timeoutMs)
        }
        if (n <= 0) throw TransportException("Đọc USB thất bại hoặc hết thời gian chờ (bulkTransfer=$n)")
        return buf.copyOf(n)
    }

    override fun readEvent(timeoutMs: Int): ByteArray? {
        val ep = interruptIn ?: return null
        if (closed) throw TransportException("Transport đã đóng")
        val n = connection.bulkTransfer(ep, eventBuffer, 0, eventBuffer.size, timeoutMs)
        if (n <= 0) return null
        return eventBuffer.copyOf(n)
    }

    override fun close() {
        if (closed) return
        closed = true
        try {
            connection.releaseInterface(iface)
        } catch (_: Exception) {
        }
        try {
            connection.close()
        } catch (_: Exception) {
        }
    }

    private companion object {
        const val WRITE_TIMEOUT_MS = 5000
        const val EVENT_BUFFER_SIZE = 64
    }
}
