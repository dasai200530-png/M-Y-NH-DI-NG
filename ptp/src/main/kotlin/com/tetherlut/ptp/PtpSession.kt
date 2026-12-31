package com.tetherlut.ptp

import java.io.ByteArrayOutputStream

private const val READ_CHUNK = 512 * 1024
private const val READ_TIMEOUT_MS = 5000

/** Phiên PTP trên một [PtpTransport]. Không an toàn đa luồng (trừ [pollEvent] dùng kênh riêng). */
class PtpSession(private val transport: PtpTransport, private val logger: PtpLogger) : AutoCloseable {
    private var nextTransactionId = 1
    private var leftover = ByteArray(0)
    private var quiet = false

    /** Lệnh lặp hàng chục lần mỗi giây (khung hình trực tiếp): không ghi log từng lệnh. */
    fun <T> quietly(block: () -> T): T {
        val before = quiet
        quiet = true
        try {
            return block()
        } finally {
            quiet = before
        }
    }

    private fun trace(line: () -> String) {
        if (!quiet) logger.log(line())
    }

    fun open(sessionId: Int = 1) {
        val op = PtpCodes.OPEN_SESSION
        val response = execute(op, listOf(sessionId), transactionId = 0, data = null).response
        check(response, op, allowAlreadyOpen = true)
    }

    fun command(code: Int, params: List<Int> = emptyList()): PtpContainer {
        val response = execute(code, params, nextTransactionId++, data = null).response
        check(response, code)
        return response
    }

    fun commandReadData(
        code: Int,
        params: List<Int> = emptyList(),
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): ByteArray {
        val result = execute(code, params, nextTransactionId++, data = null, onProgress = onProgress)
        check(result.response, code)
        return result.data ?: ByteArray(0)
    }

    fun commandWriteData(code: Int, params: List<Int> = emptyList(), data: ByteArray): PtpContainer {
        val response = execute(code, params, nextTransactionId++, data = data).response
        check(response, code)
        return response
    }

    /** Event hỏng (không giải mã được) chỉ được ghi log hex và bỏ qua, không làm chết phiên. */
    fun pollEvent(timeoutMs: Int): PtpContainer? {
        val bytes = transport.readEvent(timeoutMs) ?: return null
        val event = try {
            decodeContainer(bytes)
        } catch (e: Exception) {
            logger.log("!! event PTP hỏng bị bỏ qua (${e.message}): ${bytes.take(64).joinToString(" ") { "%02X".format(it) }}")
            return null
        }
        logger.log(
            "<- event 0x%04X params=[%s]".format(
                event.code,
                event.params.joinToString(" ") { "0x%08X".format(it) },
            ),
        )
        return event
    }

    override fun close() = transport.close()

    private class Result(val response: PtpContainer, val data: ByteArray?)

    private fun check(response: PtpContainer, operation: Int, allowAlreadyOpen: Boolean = false) {
        val ok = response.code == PtpCodes.RESPONSE_OK ||
            (allowAlreadyOpen && response.code == PtpCodes.RESPONSE_SESSION_ALREADY_OPEN)
        if (!ok) throw PtpException(response.code, operation)
    }

    private fun execute(
        code: Int,
        params: List<Int>,
        transactionId: Int,
        data: ByteArray?,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): Result {
        if (leftover.isNotEmpty()) {
            logger.log("!! bỏ ${leftover.size} byte dư từ lệnh trước (lệch đồng bộ giao thức)")
            leftover = ByteArray(0)
        }
        trace { "-> op=0x%04X tid=%d params=%s".format(code, transactionId, params) }
        transport.write(PtpContainer(ContainerType.COMMAND, code, transactionId, params).encode())
        if (data != null) {
            transport.write(PtpContainer(ContainerType.DATA, code, transactionId, payload = data).encode())
        }
        var received: ByteArray? = null
        while (true) {
            val container = readContainer(if (received == null) onProgress else { _, _ -> })
            if ((container.type == ContainerType.DATA || container.type == ContainerType.RESPONSE) &&
                container.transactionId != transactionId
            ) {
                throw TransportException(
                    "transactionId không khớp cho 0x%04X: mong đợi %d, nhận %d (%s)"
                        .format(code, transactionId, container.transactionId, container.type),
                )
            }
            when (container.type) {
                ContainerType.DATA -> {
                    received = container.payload
                    trace { "<- op=0x%04X tid=%d data=%d bytes".format(code, transactionId, container.payload.size) }
                }
                ContainerType.RESPONSE -> {
                    trace { "<- op=0x%04X tid=%d response=0x%04X".format(code, transactionId, container.code) }
                    return Result(container, received)
                }
                else -> throw TransportException("Nhận container không mong đợi (${container.type}) khi chờ response của 0x%04X".format(code))
            }
        }
    }

    /** Đọc đúng một container hoàn chỉnh theo `length` trong header; phần dư giữ lại cho lần sau. */
    private fun readContainer(onProgress: (Long, Long) -> Unit): PtpContainer {
        val out = ByteArrayOutputStream()
        var chunk = takeLeftover() ?: readChunk()
        out.write(chunk)
        while (out.size() < PTP_HEADER_SIZE) {
            chunk = readChunk()
            out.write(chunk)
        }
        val head = out.toByteArray()
        val header = try {
            decodeHeader(head)
        } catch (e: IllegalArgumentException) {
            throw TransportException("Header PTP không hợp lệ: ${e.message}")
        }
        val length = header.length.toLong() and 0xFFFFFFFFL
        if (length == 0xFFFFFFFFL) throw TransportException("Container PTP có kích thước không xác định (0xFFFFFFFF)")
        if (length < PTP_HEADER_SIZE) throw TransportException("Độ dài container PTP không hợp lệ: $length")
        if (length > Int.MAX_VALUE) throw TransportException("Container PTP quá lớn: $length byte")
        val total = length.toInt()
        val payloadTotal = (total - PTP_HEADER_SIZE).toLong()
        val isData = header.type == ContainerType.DATA
        if (isData) onProgress(minOf(out.size(), total) - PTP_HEADER_SIZE.toLong(), payloadTotal)
        while (out.size() < total) {
            out.write(readChunk())
            if (isData) onProgress(minOf(out.size(), total) - PTP_HEADER_SIZE.toLong(), payloadTotal)
        }
        val all = out.toByteArray()
        if (all.size > total) leftover = all.copyOfRange(total, all.size)
        return decodeContainer(if (all.size > total) all.copyOfRange(0, total) else all)
    }

    private fun takeLeftover(): ByteArray? {
        if (leftover.isEmpty()) return null
        val l = leftover
        leftover = ByteArray(0)
        return l
    }

    private fun readChunk(): ByteArray {
        val chunk = transport.read(READ_CHUNK, READ_TIMEOUT_MS)
        if (chunk.isEmpty()) throw TransportException("Transport trả về mảnh rỗng (hết thời gian chờ?)")
        return chunk
    }
}
