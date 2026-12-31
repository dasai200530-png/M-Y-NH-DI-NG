package com.tetherlut.edit.tablet

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.WebSocket
import java.security.SecureRandom
import java.util.concurrent.CompletionStage
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class TabletServerTest {
    @TempDir
    lateinit var dir: File

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val logs = java.util.Collections.synchronizedList(ArrayList<String>())
    private val preview = ByteArray(150_000) { (it * 31 + 7).toByte() }
    private lateinit var previewFile: File
    private lateinit var auth: TabletAuthStore
    private lateinit var hub: TabletHub
    private lateinit var router: TabletRouter
    private var server: TabletServer? = null
    private val sockets = ArrayList<WebSocket>()
    private val http = HttpClient.newHttpClient()

    private fun setUp(maxSockets: Int = 8, maxThreads: Int = 32): TabletServer {
        previewFile = File(dir, "p.jpg").also { it.writeBytes(preview) }
        val rnd = SecureRandom.getInstance("SHA1PRNG").also { it.setSeed(11L) }
        auth = TabletAuthStore(File(dir, "auth.json"), rnd) { logs.add(it) }
        hub = TabletHub(
            scope,
            { _, keys -> TabletShareResult.Ready("f1", keys.size, 7) },
            { logs.add(it) },
        )
        hub.setGallery("s1", listOf(TabletItem("p:a", 5)))
        router = TabletRouter(
            auth,
            PinGuard(now = { System.currentTimeMillis() }),
            hub,
            { _, _, _, _ -> previewFile },
            { null },
            { logs.add(it) },
        )
        val s = TabletServer(router, hub, { logs.add(it) }, pingMs = 200, maxSockets = maxSockets, maxThreads = maxThreads)
        server = s
        return s
    }

    @AfterEach
    fun tearDown() {
        for (w in sockets) {
            try {
                w.abort()
            } catch (e: Exception) {
                // bỏ qua
            }
        }
        server?.stop()
        scope.cancel()
    }

    private fun await(ms: Long = 2_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (cond()) return
            Thread.sleep(10)
        }
        fail<Unit>("điều kiện không đạt trong ${ms}ms")
    }

    private fun get(port: Int, path: String, cookie: String? = null, client: HttpClient = http): HttpResponse<ByteArray> {
        val b = HttpRequest.newBuilder(URI("http://127.0.0.1:$port$path")).GET()
        if (cookie != null) b.header("Cookie", "tl_token=$cookie")
        return client.send(b.build(), HttpResponse.BodyHandlers.ofByteArray())
    }

    private fun login(port: Int): String {
        val req = HttpRequest.newBuilder(URI("http://127.0.0.1:$port/api/login"))
            .POST(HttpRequest.BodyPublishers.ofString("""{"pin":"${auth.state().pin}"}"""))
            .build()
        val r = http.send(req, HttpResponse.BodyHandlers.ofString())
        assertEquals(200, r.statusCode())
        val set = r.headers().firstValue("set-cookie").get()
        return set.substringAfter("tl_token=").substringBefore(';')
    }

    private class Listener(val texts: LinkedBlockingQueue<String>, val closed: LinkedBlockingQueue<Int>) : WebSocket.Listener {
        private val partial = StringBuilder()
        override fun onOpen(webSocket: WebSocket) {
            webSocket.request(1)
        }

        override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
            partial.append(data)
            if (last) {
                texts.add(partial.toString())
                partial.setLength(0)
            }
            webSocket.request(1)
            return null
        }

        override fun onClose(webSocket: WebSocket, statusCode: Int, reason: String): CompletionStage<*>? {
            closed.add(statusCode)
            return null
        }
    }

    private class Conn(val ws: WebSocket, val listener: Listener)

    private fun openWs(port: Int, cookie: String?): Conn {
        val l = Listener(LinkedBlockingQueue(), LinkedBlockingQueue())
        val b = http.newWebSocketBuilder()
        if (cookie != null) b.header("Cookie", "tl_token=$cookie")
        val ws = b.buildAsync(URI("ws://127.0.0.1:$port/ws"), l).get(5, TimeUnit.SECONDS)
        sockets.add(ws)
        return Conn(ws, l)
    }

    @Test
    fun `serves the page and requires login for the web socket`() {
        val s = setUp()
        val port = s.start("127.0.0.1", 0..0)
        assertTrue(port > 0)
        val page = get(port, "/")
        assertEquals(200, page.statusCode())
        assertTrue(String(page.body(), Charsets.UTF_8).contains("/app.js"))
        assertEquals(401, get(port, "/api/me").statusCode())
        assertThrows<Exception> { openWs(port, null) }
        assertEquals(0, s.clients.value)
        // Host sai: dùng socket thô vì HttpClient không cho đặt Host.
        val status = Socket("127.0.0.1", port).use { sock ->
            sock.getOutputStream().write("GET / HTTP/1.1\r\nHost: evil.example\r\nConnection: close\r\n\r\n".toByteArray())
            sock.getInputStream().bufferedReader().readLine().split(' ')[1].toInt()
        }
        assertEquals(403, status)
    }

    @Test
    fun `web socket sends state, follows the hub and passes messages up`() {
        val s = setUp()
        val port = s.start("127.0.0.1", 0..0)
        val token = login(port)
        val c = openWs(port, token)
        val first = c.listener.texts.poll(3, TimeUnit.SECONDS)!!
        assertTrue(first.contains("\"type\":\"state\""), first)
        assertTrue(first.contains("\"sessionId\":\"s1\""), first)
        await { s.clients.value == 1 }

        hub.setGallery("s1", listOf(TabletItem("p:a", 5), TabletItem("p:b", 6)))
        val next = c.listener.texts.poll(2, TimeUnit.SECONDS)!!
        assertTrue(next.contains("p:b"), next)

        c.ws.sendText("""{"type":"select","sessionId":"s1","keys":["p:a"]}""", true).get(2, TimeUnit.SECONDS)
        await { hub.snapshot.value.selected == listOf("p:a") }

        c.ws.sendClose(WebSocket.NORMAL_CLOSURE, "").get(2, TimeUnit.SECONDS)
        await { s.clients.value == 0 }
    }

    @Test
    fun `garbage messages do not hurt the connection`() {
        val s = setUp()
        val port = s.start("127.0.0.1", 0..0)
        val c = openWs(port, login(port))
        c.listener.texts.poll(3, TimeUnit.SECONDS)
        c.ws.sendText("{nope", true).get(2, TimeUnit.SECONDS)
        c.ws.sendText("""{"type":"select","sessionId":"s1","keys":["p:a"]}""", true).get(2, TimeUnit.SECONDS)
        await { hub.snapshot.value.selected == listOf("p:a") }
        assertEquals(1, s.clients.value)
    }

    @Test
    fun `preview bytes are served exactly`() {
        val s = setUp()
        val port = s.start("127.0.0.1", 0..0)
        val token = login(port)
        val r = get(port, "/img/s1/p%3Aa/5/l.jpg", token)
        assertEquals(200, r.statusCode())
        assertEquals("image/jpeg", r.headers().firstValue("content-type").get())
        assertEquals("no-store", r.headers().firstValue("cache-control").get())
        assertArrayEquals(preview, r.body())
        assertEquals(401, get(port, "/img/s1/p%3Aa/5/l.jpg").statusCode())
        assertEquals(404, get(port, "/img/s1/p%3Ab/5/l.jpg", token).statusCode())
    }

    @Test
    fun `a deleted preview file is 404 not 500`() {
        val s = setUp()
        val port = s.start("127.0.0.1", 0..0)
        val token = login(port)
        assertTrue(previewFile.delete())
        assertEquals(404, get(port, "/img/s1/p%3Aa/5/s.jpg", token).statusCode())
        assertEquals(200, get(port, "/api/me", token).statusCode())
    }

    @Test
    fun `restart on the same port keeps cookies valid and disconnectAll drops sockets`() {
        val s = setUp()
        val port = s.start("127.0.0.1", 0..0)
        val token = login(port)
        openWs(port, token)
        await { s.clients.value == 1 }
        s.disconnectAll()
        assertEquals(0, s.clients.value)
        assertEquals(200, get(port, "/api/me", token, HttpClient.newHttpClient()).statusCode())

        s.stop()
        s.stop()
        assertEquals(0, s.clients.value)
        val again = s.start("127.0.0.1", port..port)
        assertEquals(port, again)
        assertEquals(200, get(again, "/api/me", token, HttpClient.newHttpClient()).statusCode())
        val c = openWs(again, token)
        assertTrue(c.listener.texts.poll(3, TimeUnit.SECONDS)!!.contains("state"))
        // start khi đang chạy: dừng bản cũ rồi chạy lại
        assertEquals(port, s.start("127.0.0.1", port..port))
        await { s.clients.value == 0 }
    }

    @Test
    fun `start skips a busy port and fails when none is free`() {
        val s = setUp()
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { busy ->
            val p = busy.localPort
            val got = s.start("127.0.0.1", p..(p + 1))
            assertEquals(p + 1, got)
            s.stop()
            assertThrows<IOException> { s.start("127.0.0.1", p..p) }
        }
    }

    @Test
    fun `the ninth web socket is refused with 1013`() {
        val s = setUp(maxSockets = 8)
        val port = s.start("127.0.0.1", 0..0)
        val token = login(port)
        val open = (1..8).map { openWs(port, token) }
        await { s.clients.value == 8 }
        val ninth = openWs(port, token)
        assertEquals(1013, ninth.listener.closed.poll(3, TimeUnit.SECONDS))
        assertTrue(s.clients.value <= 8)
        assertEquals(8, open.size)
    }

    @Test
    fun `oversized and broken requests never take the server down`() {
        val s = setUp()
        val port = s.start("127.0.0.1", 0..0)
        Socket("127.0.0.1", port).use { sock ->
            val head = "POST /api/login HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nContent-Length: 100000\r\nConnection: close\r\n\r\n"
            sock.getOutputStream().write(head.toByteArray())
            assertTrue(sock.getInputStream().bufferedReader().readLine().contains("413"))
        }
        Socket("127.0.0.1", port).use { sock ->
            sock.getOutputStream().write("\u0000\u0001garbage\r\n\r\n".toByteArray())
        }
        Socket("127.0.0.1", port).close()
        assertEquals(200, get(port, "/").statusCode())
    }

    @Test
    fun `a frame declaring eight gigabytes closes the socket without allocating`() {
        val s = setUp()
        val port = s.start("127.0.0.1", 0..0)
        val token = login(port)
        Socket("127.0.0.1", port).use { sock ->
            sock.soTimeout = 3_000
            val out = sock.getOutputStream()
            val handshake = "GET /ws HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nUpgrade: websocket\r\n" +
                "Connection: Upgrade\r\nSec-WebSocket-Version: 13\r\n" +
                "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nCookie: tl_token=$token\r\n\r\n"
            out.write(handshake.toByteArray())
            out.flush()
            await { s.clients.value == 1 }
            val frame = byteArrayOf(0x81.toByte(), 0xFF.toByte(), 0, 0, 0, 2, 0, 0, 0, 0, 1, 2, 3, 4)
            out.write(frame)
            out.flush()
            val input = sock.getInputStream()
            val buf = ByteArray(4096)
            var eof = false
            try {
                while (true) {
                    if (input.read(buf) < 0) {
                        eof = true
                        break
                    }
                }
            } catch (e: java.net.SocketException) {
                eof = true
            }
            assertTrue(eof, "socket phải bị đóng")
        }
        await { s.clients.value == 0 }
        assertEquals(200, get(port, "/").statusCode())
        assertTrue(logs.none { it.contains("OutOfMemoryError") }, logs.toString())
        assertTrue(logs.any { it.contains("khung WebSocket quá lớn") })
    }

    @Test
    fun `many small continuation frames over the total cap close the socket`() {
        val s = setUp()
        val port = s.start("127.0.0.1", 0..0)
        val token = login(port)
        Socket("127.0.0.1", port).use { sock ->
            sock.soTimeout = 3_000
            val out = sock.getOutputStream()
            val handshake = "GET /ws HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nUpgrade: websocket\r\n" +
                "Connection: Upgrade\r\nSec-WebSocket-Version: 13\r\n" +
                "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nCookie: tl_token=$token\r\n\r\n"
            out.write(handshake.toByteArray())
            out.flush()
            await { s.clients.value == 1 }
            val payload = ByteArray(1000) { 'a'.code.toByte() }
            fun frame(opcode: Int): ByteArray =
                byteArrayOf(opcode.toByte(), (0x80 or 126).toByte(), (payload.size shr 8).toByte(), (payload.size and 0xFF).toByte(), 1, 2, 3, 4) + payload
            var closed = false
            try {
                out.write(frame(0x01)) // text, FIN=0
                for (i in 0 until 100) { // 101 x 1000 B > 65 536 B
                    out.write(frame(0x00))
                    out.flush()
                }
            } catch (e: java.io.IOException) {
                closed = true
            }
            val input = sock.getInputStream()
            val buf = ByteArray(4096)
            try {
                while (true) {
                    if (input.read(buf) < 0) {
                        closed = true
                        break
                    }
                }
            } catch (e: java.net.SocketException) {
                closed = true
            }
            assertTrue(closed, "socket phải bị đóng")
        }
        await { s.clients.value == 0 }
        assertEquals(200, get(port, "/").statusCode())
        assertTrue(logs.any { it.contains("phân mảnh quá lớn") }, logs.toString())
    }

    @Test
    fun `logs never contain the pin, a token or a cookie`() {
        val s = setUp()
        val port = s.start("127.0.0.1", 0..0)
        val pin = auth.state().pin
        val token = login(port)
        openWs(port, token)
        get(port, "/img/s1/p%3Aa/5/s.jpg", token)
        val wrong = if (pin == "000000") "000001" else "000000"
        http.send(
            HttpRequest.newBuilder(URI("http://127.0.0.1:$port/api/login"))
                .POST(HttpRequest.BodyPublishers.ofString("""{"pin":"$wrong"}""")).build(),
            HttpResponse.BodyHandlers.discarding(),
        )
        s.stop()
        for (line in logs) {
            assertFalse(line.contains(pin), line)
            assertFalse(line.contains(token), line)
            assertFalse(line.contains("tl_token"), line)
            assertFalse(line.contains("cookie", ignoreCase = true), line)
        }
    }
}
