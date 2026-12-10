package com.tetherlut.ptp

/**
 * Transport giả để dựng kịch bản hội thoại với máy ảnh.
 * - [enqueueRead]/[enqueueResponse]/[enqueueData]: các mảnh byte mà `read` lần lượt trả về.
 * - [enqueueEvent]: các event mà `readEvent` trả về (hết hàng đợi thì trả null).
 * - [writes]: mọi lần `write`; [writtenContainers] giải mã chúng.
 * - [throwAtRead]: lần đọc thứ N (tính từ 1) ném [TransportException].
 */
class FakeTransport : PtpTransport {
    private val reads = ArrayDeque<ByteArray>()
    private val events = ArrayDeque<ByteArray>()
    val writes = mutableListOf<ByteArray>()
    var throwAtRead: Int? = null
    var readCount = 0
        private set
    var closed = false
        private set

    fun enqueueRead(chunk: ByteArray) {
        reads.addLast(chunk)
    }

    fun enqueueEvent(bytes: ByteArray) {
        events.addLast(bytes)
    }

    fun enqueueResponse(code: Int, transactionId: Int, params: List<Int> = emptyList()) {
        enqueueRead(PtpContainer(ContainerType.RESPONSE, code, transactionId, params).encode())
    }

    /** Data container, cắt thành các mảnh [chunkSize] byte (mặc định: một mảnh). */
    fun enqueueData(code: Int, transactionId: Int, payload: ByteArray, chunkSize: Int = Int.MAX_VALUE) {
        val bytes = PtpContainer(ContainerType.DATA, code, transactionId, payload = payload).encode()
        var offset = 0
        while (offset < bytes.size) {
            val end = if (bytes.size - offset <= chunkSize) bytes.size else offset + chunkSize
            enqueueRead(bytes.copyOfRange(offset, end))
            offset = end
        }
    }

    fun writtenContainers(): List<PtpContainer> = writes.map { decodeContainer(it) }

    override fun write(bytes: ByteArray) {
        writes.add(bytes)
    }

    override fun read(maxBytes: Int, timeoutMs: Int): ByteArray {
        readCount++
        if (readCount == throwAtRead) throw TransportException("FakeTransport: lỗi đọc ở lần $readCount")
        val chunk = reads.removeFirstOrNull() ?: throw TransportException("FakeTransport: hết dữ liệu kịch bản")
        if (chunk.size <= maxBytes) return chunk
        reads.addFirst(chunk.copyOfRange(maxBytes, chunk.size))
        return chunk.copyOfRange(0, maxBytes)
    }

    override fun readEvent(timeoutMs: Int): ByteArray? = events.removeFirstOrNull()

    override fun close() {
        closed = true
    }
}
