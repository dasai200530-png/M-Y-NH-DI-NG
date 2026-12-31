package com.tetherlut.edit.tablet

import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoWSD
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Máy chủ HTTP + WebSocket nội bộ cho màn khách (NanoHTTPD, ẩn hoàn toàn khỏi API công khai).
 * Mọi lỗi, kể cả [Throwable], chỉ ghi tên lớp lỗi rồi trả 500 hoặc đóng socket.
 */
class TabletServer(
    private val router: TabletRouter,
    private val hub: TabletHub,
    private val log: (String) -> Unit,
    private val pingMs: Long = 15_000,
    private val maxSockets: Int = 8,
    private val maxThreads: Int = 16,
) {
    private val clientCount = MutableStateFlow(0)
    private val sockets = ArrayList<TabletSocket>()
    private var engine: Engine? = null
    @Volatile
    private var scope: CoroutineScope? = null

    /** Số WebSocket đang mở. */
    val clients: StateFlow<Int> get() = clientCount

    /** Thử lần lượt các cổng, trả cổng thực (cổng 0 → cổng tạm). Hết cổng → [IOException]. */
    @Synchronized
    fun start(host: String, ports: IntRange): Int {
        stop()
        var last: IOException? = null
        for (port in ports) {
            val e = Engine(host, port)
            try {
                e.start(SOCKET_TIMEOUT_MS, true)
            } catch (ex: IOException) {
                last = ex
                log("Không mở được cổng màn khách: ${ex.javaClass.simpleName}")
                safeStop(e)
                continue
            }
            val bound = e.listeningPort
            e.expectedHost = "$host:$bound"
            engine = e
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            return bound
        }
        throw IOException("Không còn cổng trống cho màn khách", last)
    }

    /** Gọi nhiều lần không lỗi. */
    @Synchronized
    fun stop() {
        scope?.cancel()
        scope = null
        closeSockets()
        engine?.let { safeStop(it) }
        engine = null
    }

    /** Đóng mọi kết nối của máy tính bảng nhưng giữ máy chủ lắng nghe. */
    @Synchronized
    fun disconnectAll() {
        closeSockets()
        try {
            engine?.closeClients()
        } catch (t: Throwable) {
            log("Lỗi đóng kết nối màn khách: ${t.javaClass.simpleName}")
        }
    }

    private fun closeSockets() {
        val copy = synchronized(sockets) {
            val c = ArrayList(sockets)
            sockets.clear()
            clientCount.value = 0
            c
        }
        for (s in copy) s.shutdown()
    }

    private fun safeStop(e: Engine) {
        try {
            e.stop()
        } catch (t: Throwable) {
            log("Lỗi dừng máy chủ màn khách: ${t.javaClass.simpleName}")
        }
    }

    private fun register(s: TabletSocket): Boolean = synchronized(sockets) {
        if (sockets.size >= maxSockets) {
            false
        } else {
            sockets.add(s)
            clientCount.value = sockets.size
            true
        }
    }

    private fun unregister(s: TabletSocket) {
        synchronized(sockets) {
            if (sockets.remove(s)) clientCount.value = sockets.size
        }
    }

    private class Status(private val code: Int) : NanoHTTPD.Response.IStatus {
        override fun getRequestStatus(): Int = code
        override fun getDescription(): String = "$code ${reason(code)}"

        private fun reason(c: Int): String = when (c) {
            200 -> "OK"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            403 -> "Forbidden"
            404 -> "Not Found"
            405 -> "Method Not Allowed"
            413 -> "Payload Too Large"
            429 -> "Too Many Requests"
            503 -> "Service Unavailable"
            else -> if (c in 200..299) "OK" else if (c in 400..499) "Client Error" else "Internal Server Error"
        }
    }

    /** Bộ chạy tối đa [maxThreads] luồng daemon; quá thì đóng socket ngay. Lỗi trong luồng không bao giờ làm sập tiến trình. */
    private inner class Runner : NanoHTTPD.AsyncRunner {
        private val running = CopyOnWriteArrayList<NanoHTTPD.ClientHandler>()

        override fun exec(handler: NanoHTTPD.ClientHandler) {
            if (running.size >= maxThreads) {
                log("Quá nhiều kết nối màn khách, đóng bớt")
                handler.close()
                return
            }
            running.add(handler)
            val t = Thread({
                try {
                    handler.run()
                } catch (th: Throwable) {
                    log("Lỗi luồng màn khách: ${th.javaClass.simpleName}")
                } finally {
                    running.remove(handler)
                }
            }, "tablet-http")
            t.isDaemon = true
            t.setUncaughtExceptionHandler { _, th -> log("Lỗi luồng màn khách: ${th.javaClass.simpleName}") }
            try {
                t.start()
            } catch (th: Throwable) {
                running.remove(handler)
                handler.close()
                log("Không tạo được luồng màn khách: ${th.javaClass.simpleName}")
            }
        }

        override fun closed(handler: NanoHTTPD.ClientHandler) {
            running.remove(handler)
        }

        override fun closeAll() {
            for (h in running) {
                try {
                    h.close()
                } catch (th: Throwable) {
                    log("Lỗi đóng kết nối: ${th.javaClass.simpleName}")
                }
            }
            running.clear()
        }
    }

    private inner class Engine(host: String, port: Int) : NanoWSD(host, port) {
        @Volatile
        var expectedHost: String = ""

        init {
            asyncRunner = Runner()
        }

        /** Đóng mọi kết nối đang mở nhưng vẫn lắng nghe (khác [closeAllConnections], vốn dừng cả máy chủ). */
        fun closeClients() {
            asyncRunner.closeAll()
        }

        override fun useGzipWhenAccepted(r: Response): Boolean = false

        override fun createServerRunnable(timeout: Int): ServerRunnable {
            return object : ServerRunnable(timeout) {
                override fun run() {
                    try {
                        super.run()
                    } catch (t: Throwable) {
                        log("Lỗi vòng nhận kết nối màn khách: ${t.javaClass.simpleName}")
                    }
                }
            }
        }

        override fun createClientHandler(finalAccept: Socket, inputStream: InputStream): ClientHandler =
            NoDnsHandler(inputStream, finalAccept)

        /** Như bản gốc, nhưng dựng [HTTPSession] với địa chỉ đã có tên để không tra DNS ngược mỗi kết nối. */
        private inner class NoDnsHandler(
            private val input: InputStream,
            private val socket: Socket,
        ) : ClientHandler(input, socket) {
            override fun run() {
                var output: java.io.OutputStream? = null
                try {
                    output = socket.getOutputStream()
                    val ip = socket.inetAddress
                    val named = InetAddress.getByAddress(ip.hostAddress, ip.address)
                    val session = HTTPSession(tempFileManagerFactory.create(), input, output, named)
                    while (!socket.isClosed) session.execute()
                } catch (e: Exception) {
                    // Đóng kết nối là cách kết thúc bình thường; không ghi lại.
                } catch (t: Throwable) {
                    log("Lỗi kết nối màn khách: ${t.javaClass.simpleName}")
                } finally {
                    closeQuietly(output)
                    closeQuietly(input)
                    closeQuietly(socket)
                    asyncRunner.closed(this)
                }
            }
        }

        private fun closeQuietly(c: AutoCloseable?) {
            try {
                c?.close()
            } catch (e: Exception) {
                // bỏ qua
            }
        }

        override fun serve(session: IHTTPSession): Response = try {
            if (isWebsocketRequested(session)) {
                val rejection = router.webSocketRejection(toRequest(session, null), expectedHost)
                if (rejection != null) toResponse(rejection) else super.serve(session)
            } else {
                serveHttp(session)
            }
        } catch (t: Throwable) {
            log("Lỗi máy chủ màn khách: ${t.javaClass.simpleName}")
            internalError()
        }

        override fun serveHttp(session: IHTTPSession): Response {
            var body: String? = null
            if (session.method == Method.POST) {
                val len = session.headers["content-length"]?.toLongOrNull() ?: 0L
                if (len > MAX_BODY) {
                    val r = newFixedLengthResponse(Status(413), "application/json; charset=utf-8", "{\"error\":\"Yêu cầu quá lớn\"}")
                    r.closeConnection(true)
                    return r
                }
                if (len > 0) body = readBody(session.inputStream, len.toInt())
            }
            val response = router.handle(toRequest(session, body), expectedHost)
            return toResponse(response)
        }

        private fun readBody(input: InputStream, len: Int): String? {
            val buf = ByteArray(len)
            var off = 0
            while (off < len) {
                val n = input.read(buf, off, len - off)
                if (n < 0) return null
                off += n
            }
            return String(buf, Charsets.UTF_8)
        }

        private fun toRequest(session: IHTTPSession, body: String?): TabletRequest {
            val headers = HashMap<String, String>()
            for ((k, v) in session.headers) headers[k.lowercase()] = v
            return TabletRequest(session.method.name, session.uri, headers, session.remoteIpAddress ?: "", body)
        }

        private fun toResponse(r: TabletResponse): Response {
            val file = r.file
            val out: Response = if (file != null) {
                try {
                    newFixedLengthResponse(Status(r.status), r.contentType, FileInputStream(file), file.length())
                } catch (e: IOException) {
                    return newFixedLengthResponse(
                        Status(404), "application/json; charset=utf-8", "{\"error\":\"Ảnh không còn\"}",
                    ).also { it.addHeader("Cache-Control", "no-store") }
                }
            } else {
                newFixedLengthResponse(Status(r.status), r.contentType, java.io.ByteArrayInputStream(r.bytes), r.bytes.size.toLong())
            }
            for ((k, v) in r.headers) out.addHeader(k, v)
            return out
        }

        private fun internalError(): Response {
            val r = newFixedLengthResponse(Status(500), "application/json; charset=utf-8", "{\"error\":\"Lỗi máy chủ\"}")
            r.addHeader("Cache-Control", "no-store")
            r.closeConnection(true)
            return r
        }

        override fun openWebSocket(handshake: IHTTPSession): WebSocket =
            TabletSocket(GuardedSession(handshake, FrameGuard(handshake.inputStream, MAX_FRAME, log)))
    }

    /** Cho [NanoWSD.WebSocket] đọc qua [FrameGuard] thay vì luồng gốc. */
    private class GuardedSession(
        private val delegate: NanoHTTPD.IHTTPSession,
        private val guarded: InputStream,
    ) : NanoHTTPD.IHTTPSession by delegate {
        override fun getInputStream(): InputStream = guarded
    }

    /**
     * Soi tiêu đề từng khung WebSocket đến; độ dài khai báo (kể cả 16/64 bit) vượt [max] thì ném [IOException]
     * trước khi NanoWSD cấp phát bộ nhớ cho nội dung khung.
     */
    private class FrameGuard(
        input: InputStream,
        private val max: Long,
        private val log: (String) -> Unit,
    ) : java.io.FilterInputStream(input) {
        private var stage = 0
        private var extLeft = 0
        private var len = 0L
        private var masked = false
        private var maskLeft = 0
        private var payloadLeft = 0L
        private var fin = false
        private var control = false
        private var messageTotal = 0L

        override fun markSupported(): Boolean = false

        override fun read(): Int {
            val b = super.read()
            if (b >= 0) feed(b)
            return b
        }

        override fun read(b: ByteArray, off: Int, length: Int): Int {
            val n = super.read(b, off, length)
            for (i in 0 until n) feed(b[off + i].toInt() and 0xFF)
            return n
        }

        override fun skip(n: Long): Long {
            val buf = ByteArray(minOf(n, 4096L).toInt().coerceAtLeast(0))
            if (buf.isEmpty()) return 0
            val r = read(buf, 0, buf.size)
            return if (r < 0) 0 else r.toLong()
        }

        private fun feed(b: Int) {
            when (stage) {
                0 -> {
                    fin = b and 0x80 != 0
                    control = (b and 0x0F) >= 8
                    stage = 1
                }
                1 -> {
                    masked = b and 0x80 != 0
                    val l = b and 0x7F
                    if (l < 126) {
                        len = l.toLong()
                        afterLength()
                    } else {
                        extLeft = if (l == 126) 2 else 8
                        len = 0
                        stage = 2
                    }
                }
                2 -> {
                    len = (len shl 8) or b.toLong()
                    extLeft--
                    if (extLeft == 0) afterLength()
                }
                3 -> {
                    maskLeft--
                    if (maskLeft == 0) startPayload()
                }
                else -> {
                    payloadLeft--
                    if (payloadLeft == 0L) stage = 0
                }
            }
        }

        private fun afterLength() {
            if (len < 0 || len > max) {
                log("IOException: khung WebSocket quá lớn, đóng kết nối")
                throw IOException("Khung WebSocket quá lớn")
            }
            if (!control) {
                // NanoWSD gom mọi khung nối tiếp đến khi FIN: cộng dồn cả tin nhắn (mỗi khung tính tối thiểu 1 byte).
                messageTotal += maxOf(len, 1L)
                if (messageTotal > max) {
                    log("IOException: tin nhắn WebSocket phân mảnh quá lớn, đóng kết nối")
                    throw IOException("Tin nhắn WebSocket quá lớn")
                }
                if (fin) messageTotal = 0
            }
            if (masked) {
                maskLeft = 4
                stage = 3
            } else {
                startPayload()
            }
        }

        private fun startPayload() {
            if (len == 0L) {
                stage = 0
            } else {
                payloadLeft = len
                stage = 4
            }
        }
    }

    private inner class TabletSocket(handshake: NanoHTTPD.IHTTPSession) : NanoWSD.WebSocket(handshake) {
        private var job: kotlinx.coroutines.Job? = null
        private var registered = false

        override fun onOpen() {
            if (!register(this)) {
                log("Từ chối WebSocket: quá số kết nối")
                try {
                    sendFrame(NanoWSD.WebSocketFrame(NanoWSD.WebSocketFrame.OpCode.Close, true, byteArrayOf(0x03, 0xF5.toByte())))
                } catch (e: Exception) {
                    // bỏ qua
                }
                return
            }
            registered = true
            val sc = scope
            if (sc == null) {
                shutdown()
                return
            }
            job = sc.launch {
                launch {
                    try {
                        hub.snapshot.collect { snap -> sendText(TabletProtocol.encode(snap)) }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        log("Lỗi gửi trạng thái màn khách: ${t.javaClass.simpleName}")
                        shutdown()
                    }
                }
                while (isActive) {
                    delay(pingMs)
                    try {
                        ping(ByteArray(0))
                    } catch (t: Throwable) {
                        shutdown()
                        break
                    }
                }
            }
        }

        private fun sendText(text: String) {
            if (!isOpen) return
            send(text)
        }

        override fun onClose(code: NanoWSD.WebSocketFrame.CloseCode?, reason: String?, initiatedByRemote: Boolean) {
            job?.cancel()
            if (registered) unregister(this)
        }

        override fun onMessage(message: NanoWSD.WebSocketFrame) {
            try {
                if (!registered) return
                hub.onClientMessage(message.textPayload ?: return)
            } catch (t: Throwable) {
                log("Lỗi thông điệp WebSocket: ${t.javaClass.simpleName}")
            }
        }

        override fun onPong(pong: NanoWSD.WebSocketFrame?) {
        }

        override fun onException(exception: IOException) {
            // Mất kết nối là chuyện thường; không ghi nội dung.
        }

        /** Đóng và bỏ socket; không bao giờ ném. */
        fun shutdown() {
            job?.cancel()
            unregister(this)
            try {
                close(NanoWSD.WebSocketFrame.CloseCode.GoingAway, "", false)
            } catch (t: Throwable) {
                // đã đóng
            }
        }
    }

    private companion object {
        const val SOCKET_TIMEOUT_MS = 45_000
        const val MAX_BODY = 4_096L
        const val MAX_FRAME = 65_536L
    }
}
