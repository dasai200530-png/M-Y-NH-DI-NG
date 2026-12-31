package com.tetherlut.ptp

import java.io.ByteArrayOutputStream

/** Phần chung của các máy ảnh giả: tách lệnh, dữ liệu, trả lời và cắt mảnh như cổng USB thật. */
abstract class FakePtpCamera : PtpTransport {
    var closed = false
        private set
    private val out = ArrayDeque<ByteArray>()
    protected val events = ArrayDeque<ByteArray>()
    private var command: PtpContainer? = null

    /** Lệnh có kèm dữ liệu gửi xuống máy ảnh. */
    protected abstract fun carriesData(code: Int): Boolean

    /** Trả lời một lệnh: gọi [data] nếu có dữ liệu trả về, rồi trả mã kết quả. */
    protected abstract fun handle(c: PtpContainer, sent: ByteArray): Int

    /** Tham số kèm trong câu trả lời của lệnh vừa xử lý. */
    protected var responseParams: List<Int> = emptyList()

    protected fun data(c: PtpContainer, bytes: ByteArray) {
        out += PtpContainer(ContainerType.DATA, c.code, c.transactionId, payload = bytes).encode()
    }

    @Synchronized
    override fun write(bytes: ByteArray) {
        if (closed) throw TransportException("đã đóng")
        val c = decodeContainer(bytes)
        val cmd = if (c.type == ContainerType.COMMAND) {
            command = c
            if (carriesData(c.code)) return
            c
        } else {
            command!!
        }
        responseParams = emptyList()
        val code = handle(cmd, if (c === cmd) ByteArray(0) else c.payload)
        out += PtpContainer(ContainerType.RESPONSE, code, cmd.transactionId, responseParams).encode()
    }

    @Synchronized
    override fun read(maxBytes: Int, timeoutMs: Int): ByteArray {
        if (closed) throw TransportException("đã đóng")
        val chunk = out.removeFirstOrNull() ?: throw TransportException("máy ảnh giả không có gì để trả lời")
        if (chunk.size <= maxBytes) return chunk
        out.addFirst(chunk.copyOfRange(maxBytes, chunk.size))
        return chunk.copyOf(maxBytes)
    }

    @Synchronized
    override fun readEvent(timeoutMs: Int): ByteArray? = events.removeFirstOrNull()

    @Synchronized
    override fun close() {
        closed = true
    }

    protected fun objectInfo(name: String, size: Int) = Le()
        .u32(0x10001).u16(PtpCodes.FORMAT_JPEG).u16(0).u32(size)
        .u16(PtpCodes.FORMAT_JPEG).u32(0).u32(0).u32(0)
        .u32(6000).u32(4000).u32(24).u32(0).u16(0).u32(0).u32(1)
        .str(name).str("20261231T101500").str("").str("")
        .bytes()

    protected fun deviceInfo(maker: String, model: String) = Le()
        .u16(100).u32(11).u16(100).str("").u16(0)
        .u32(0).u32(0).u32(0).u32(0).u32(0)
        .str(maker).str(model).str("1.0").str("")
        .bytes()

    protected class Le {
        private val out = ByteArrayOutputStream()
        fun u8(v: Int) = apply { out.write(v) }
        fun u16(v: Int) = u8(v).u8(v shr 8)
        fun u32(v: Int) = u16(v).u16(v shr 16)
        fun u64(v: Long) = u32(v.toInt()).u32((v shr 32).toInt())
        fun raw(b: ByteArray) = apply { out.write(b) }
        fun str(s: String) = apply {
            if (s.isEmpty()) return u8(0)
            u8(s.length + 1)
            out.write(s.toByteArray(Charsets.UTF_16LE))
            u16(0)
        }
        fun bytes(): ByteArray = out.toByteArray()
    }
}

internal fun ByteArray.le(at: Int, bytes: Int = 4): Int = (0 until bytes).fold(0) { v, i -> v or ((this[at + i].toInt() and 0xFF) shl (8 * i)) }
