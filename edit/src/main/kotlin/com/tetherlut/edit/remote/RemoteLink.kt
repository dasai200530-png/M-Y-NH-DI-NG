package com.tetherlut.edit.remote

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicInteger

/** Nhận tin của một kết nối; gọi trên luồng đọc của kết nối đó. */
interface LinkListener {
    /** Máy chụp vừa có máy điều khiển nối vào; gọi trước mọi [onPacket] của kết nối đó. */
    fun onOpen(link: RemoteLink) = Unit

    fun onPacket(link: RemoteLink, packet: Packet)

    /** Đúng một lần khi kết nối kết thúc, vì bất cứ lý do gì. */
    fun onClosed(link: RemoteLink)
}

/**
 * Một kết nối đã ghép xong. Thứ tự gửi: lệnh trước, rồi khung hình sống, rồi mới tới mảnh tệp, nên chép tệp lớn không làm
 * nút bấm bị trễ. Khung hình: chỉ giữ khung mới nhất và chờ bên kia báo đã hiện ([RemoteMsg.FrameAck]), nên mạng yếu thì
 * hình giật chứ không trễ dần.
 */
class RemoteLink internal constructor(
    private val socket: Socket,
    private val channel: SecureChannel,
    val peerName: String,
    private val listener: LinkListener,
    private val log: (String) -> Unit,
) {
    private class Sending(val shotId: String, val bytes: Long, val open: () -> InputStream) {
        var stream: InputStream? = null
        var started = false
    }

    private val lock = Object()
    private val control = ArrayDeque<ByteArray>()
    private val files = ArrayDeque<Sending>()
    private var frame: ByteArray? = null
    private var frameId = 0
    private var acked = 0
    private var closed = false
    private var lastSentNs = System.nanoTime()

    val isOpen: Boolean get() = synchronized(lock) { !closed }

    internal fun start() {
        thread("remote-write") { writeLoop() }
        thread("remote-read") { readLoop() }
    }

    fun send(msg: RemoteMsg) = enqueue(RemoteWire.encode(Packet.Control(msg)))

    fun sendPreview(shotId: String, jpeg: ByteArray) = enqueue(RemoteWire.encode(Packet.Preview(shotId, jpeg)))

    /** Có nên nén khung kế tiếp không: false khi bên kia còn chưa hiện kịp các khung đã gửi. */
    val wantsFrame: Boolean get() = synchronized(lock) { !closed && frame == null && frameId - acked < MAX_IN_FLIGHT }

    fun offerFrame(jpeg: ByteArray) = synchronized(lock) {
        if (!closed) {
            frame = jpeg
            lock.notifyAll()
        }
    }

    /** Xếp hàng gửi một tệp; lỗi đọc tệp được báo bằng `FileEnd(ok = false)`. */
    fun sendFile(shotId: String, bytes: Long, open: () -> InputStream) = synchronized(lock) {
        if (!closed && files.none { it.shotId == shotId }) {
            files.addLast(Sending(shotId, bytes, open))
            lock.notifyAll()
        }
    }

    fun close() {
        val first = synchronized(lock) {
            val was = !closed
            closed = true
            lock.notifyAll()
            was
        }
        if (!first) return
        closeQuietly(socket)
        listener.onClosed(this)
    }

    private fun enqueue(raw: ByteArray) = synchronized(lock) {
        if (!closed) {
            control.addLast(raw)
            lock.notifyAll()
        }
    }

    private fun writeLoop() {
        try {
            while (true) {
                channel.write(next() ?: break)
                lastSentNs = System.nanoTime()
            }
        } catch (e: Exception) {
            logEnd("ghi", e)
        } finally {
            synchronized(lock) { files.forEach { closeQuietly(it.stream) } }
            close()
        }
    }

    /** Gói kế tiếp cần gửi (chờ nếu chưa có); null khi đã đóng. */
    private fun next(): ByteArray? {
        var sending: Sending? = null
        synchronized(lock) {
            while (sending == null) {
                if (closed) return null
                control.removeFirstOrNull()?.let { return it }
                frame?.takeIf { frameId - acked < MAX_IN_FLIGHT }?.let {
                    frame = null
                    return RemoteWire.encode(Packet.Frame(++frameId, it))
                }
                sending = files.firstOrNull()
                if (sending == null) {
                    // Im lặng quá lâu thì báo còn sống, để bên kia không tưởng đã mất mạng.
                    val left = PING_MS - (System.nanoTime() - lastSentNs) / 1_000_000
                    if (left <= 0) return RemoteWire.encode(Packet.Control(RemoteMsg.Ping))
                    lock.wait(left)
                }
            }
        }
        return nextOf(checkNotNull(sending))
    }

    /** Mảnh kế tiếp của tệp; đọc đĩa ngoài khóa. */
    private fun nextOf(s: Sending): ByteArray {
        val msg = try {
            if (!s.started) {
                s.stream = s.open()
                s.started = true
                RemoteMsg.FileStart(s.shotId, s.bytes)
            } else {
                val buf = ByteArray(CHUNK)
                val n = checkNotNull(s.stream).readNBytesCompat(buf)
                if (n > 0) return RemoteWire.encode(Packet.Chunk(if (n == buf.size) buf else buf.copyOf(n)))
                RemoteMsg.FileEnd(s.shotId, true)
            }
        } catch (e: Exception) {
            log("Điều khiển từ xa: không đọc được tệp để gửi: ${e.javaClass.simpleName}")
            RemoteMsg.FileEnd(s.shotId, false)
        }
        if (msg is RemoteMsg.FileEnd) {
            closeQuietly(s.stream)
            synchronized(lock) { files.remove(s) }
        }
        return RemoteWire.encode(Packet.Control(msg))
    }

    private fun InputStream.readNBytesCompat(buf: ByteArray): Int {
        var off = 0
        while (off < buf.size) {
            val n = read(buf, off, buf.size - off)
            if (n < 0) break
            off += n
        }
        return off
    }

    private fun readLoop() {
        try {
            socket.soTimeout = DEAD_MS
            while (true) {
                val p = RemoteWire.decode(channel.read()) ?: continue
                val msg = (p as? Packet.Control)?.msg
                when (msg) {
                    is RemoteMsg.Ping -> continue
                    is RemoteMsg.FrameAck -> synchronized(lock) {
                        acked = maxOf(acked, minOf(msg.id, frameId))
                        lock.notifyAll()
                    }
                    else -> listener.onPacket(this, p)
                }
            }
        } catch (e: Exception) {
            logEnd("đọc", e)
        } finally {
            close()
        }
    }

    private fun logEnd(what: String, e: Exception) {
        if (isOpen && e !is EOFException) log("Điều khiển từ xa: ngắt khi $what: ${e.javaClass.simpleName}")
    }

    private fun thread(name: String, body: () -> Unit) = Thread({
        try {
            body()
        } catch (t: Throwable) {
            // Kể cả OutOfMemoryError: chỉ mất kết nối này, không sập app.
            log("Điều khiển từ xa: lỗi luồng $name: ${t.javaClass.simpleName}")
            close()
        }
    }, name).apply { isDaemon = true }.start()

    companion object {
        private const val MAX_IN_FLIGHT = 2
        private const val CHUNK = 64 * 1024
        internal const val PING_MS = 1_500L

        /** Không nghe thấy gì trong chừng này thì coi như mất mạng. */
        internal const val DEAD_MS = 6_000
        internal const val HANDSHAKE_MS = 5_000

        internal fun closeQuietly(c: AutoCloseable?) {
            try {
                c?.close()
            } catch (_: Exception) {
                // đã đóng
            }
        }

        /** Dựng kênh mã hóa rồi trao đổi lời chào. Ném lỗi thì người gọi đóng [socket]. */
        internal fun handshake(
            socket: Socket,
            code: String,
            host: Boolean,
            myName: String,
            listener: LinkListener,
            log: (String) -> Unit,
        ): RemoteLink {
            socket.tcpNoDelay = true
            socket.soTimeout = HANDSHAKE_MS
            val channel = SecureChannel.open(socket.getInputStream(), socket.getOutputStream(), code, host)
            val hello = RemoteWire.encode(Packet.Control(RemoteMsg.Hello(myName)))
            // Máy điều khiển chào trước. Sai mã thì máy chụp ngắt luôn, không gửi gì để lần theo.
            if (!host) channel.write(hello)
            val raw = try {
                channel.read()
            } catch (e: EOFException) {
                throw if (host) e else WrongCodeException()
            } catch (e: java.net.SocketException) {
                throw if (host) e else WrongCodeException()
            }
            val theirs = (RemoteWire.decode(raw) as? Packet.Control)?.msg as? RemoteMsg.Hello ?: throw NotOurAppException()
            if (host) channel.write(hello)
            return RemoteLink(socket, channel, theirs.name.take(40), listener, log)
        }
    }
}

/** Bên máy điều khiển: nối tới máy chụp. Chặn luồng gọi. */
object RemoteClient {
    /**
     * [openers]: các cách mở socket, thử lần lượt (trên Android phải gắn socket vào đúng mạng Wi-Fi, vì điểm phát sóng
     * không có Internet thì máy ưu tiên 4G). Lỗi cuối cùng được ném ra.
     */
    fun connect(
        pair: RemotePair,
        myName: String,
        listener: LinkListener,
        log: (String) -> Unit,
        openers: List<() -> Socket> = listOf({ Socket() }),
        connectMs: Int = 3_000,
    ): RemoteLink {
        var last: IOException = IOException("Không có mạng")
        for (open in openers) {
            val socket = try {
                open()
            } catch (e: IOException) {
                last = e
                continue
            }
            try {
                socket.connect(InetSocketAddress(InetAddress.getByName(pair.host), pair.port), connectMs)
            } catch (e: IOException) {
                RemoteLink.closeQuietly(socket)
                last = e
                continue
            }
            return try {
                RemoteLink.handshake(socket, pair.code, false, myName, listener, log).also { it.start() }
            } catch (e: Exception) {
                RemoteLink.closeQuietly(socket)
                throw e as? IOException ?: IOException(e)
            }
        }
        throw last
    }
}

/**
 * Bên máy chụp: chờ máy điều khiển. Mỗi lúc chỉ một máy; máy vào sau với đúng mã thay máy cũ (nối lại sau khi rớt mạng).
 * Sai mã nhiều lần thì nghỉ một lúc, để không dò được mã.
 */
class RemoteHost(
    private val myName: String,
    private val code: () -> String,
    private val listener: LinkListener,
    private val log: (String) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private var server: ServerSocket? = null
    private var link: RemoteLink? = null
    private var failures = 0
    private var lockedUntil = 0L
    private val shaking = AtomicInteger()

    /** Mở cổng trống đầu tiên trong [ports] trên [ip], trả cổng. */
    @Synchronized
    fun start(ip: String, ports: Iterable<Int>): Int {
        stop()
        var last: IOException? = null
        for (port in ports) {
            val s = ServerSocket()
            try {
                s.reuseAddress = true
                s.bind(InetSocketAddress(InetAddress.getByName(ip), port), 4)
            } catch (e: IOException) {
                RemoteLink.closeQuietly(s)
                last = e
                continue
            }
            server = s
            Thread({ acceptLoop(s) }, "remote-accept").apply { isDaemon = true }.start()
            return s.localPort
        }
        throw IOException("Không còn cổng trống", last)
    }

    fun stop() {
        val old = synchronized(this) {
            RemoteLink.closeQuietly(server)
            server = null
            link.also { link = null }
        }
        old?.close()
    }

    private fun acceptLoop(s: ServerSocket) {
        while (!s.isClosed) {
            val socket = try {
                s.accept()
            } catch (e: IOException) {
                if (!s.isClosed) log("Điều khiển từ xa: lỗi chờ kết nối: ${e.javaClass.simpleName}")
                break
            }
            if (synchronized(this) { now() < lockedUntil } || shaking.get() >= MAX_SHAKING) {
                RemoteLink.closeQuietly(socket)
                continue
            }
            shaking.incrementAndGet()
            Thread({
                try {
                    greet(s, socket)
                } finally {
                    shaking.decrementAndGet()
                }
            }, "remote-hello").apply { isDaemon = true }.start()
        }
    }

    private fun greet(s: ServerSocket, socket: Socket) {
        val fresh = try {
            RemoteLink.handshake(socket, code(), true, myName, listener, log)
        } catch (t: Throwable) {
            RemoteLink.closeQuietly(socket)
            if (t is WrongCodeException) countFailure()
            if (t !is SocketTimeoutException && t !is EOFException) log("Điều khiển từ xa: không ghép được: ${t.javaClass.simpleName}")
            return
        }
        val old = synchronized(this) {
            if (server !== s) null else {
                failures = 0
                link.also { link = fresh }
            }
        }
        old?.close()
        if (synchronized(this) { link === fresh }) {
            listener.onOpen(fresh)
            fresh.start()
        } else {
            fresh.close()
        }
    }

    private fun countFailure() = synchronized(this) {
        if (++failures >= MAX_FAILURES) {
            failures = 0
            lockedUntil = now() + LOCK_MS
            log("Điều khiển từ xa: sai mã nhiều lần, tạm khóa")
        }
    }

    companion object {
        const val MAX_FAILURES = 5
        const val LOCK_MS = 30_000L
        private const val MAX_SHAKING = 3
    }
}
