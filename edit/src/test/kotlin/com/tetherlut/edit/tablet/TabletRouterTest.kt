package com.tetherlut.edit.tablet

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.security.SecureRandom

class TabletRouterTest {
    @TempDir
    lateinit var dir: File

    private val host = "192.168.43.1:8765"
    private val ip = "192.168.43.20"
    private var now = 0L
    private val logs = java.util.Collections.synchronizedList(ArrayList<String>())
    private val previewCalls = java.util.concurrent.atomic.AtomicInteger()
    private var previewResult: () -> File? = { null }
    private lateinit var jpeg: File
    private lateinit var auth: TabletAuthStore
    private lateinit var hub: TabletHub
    private lateinit var router: TabletRouter

    private fun setUp() {
        jpeg = File(dir, "p.jpg").also { it.writeBytes(byteArrayOf(1, 2, 3, 4)) }
        previewResult = { jpeg }
        val rnd = SecureRandom.getInstance("SHA1PRNG").also { it.setSeed(5L) }
        auth = TabletAuthStore(File(dir, "auth.json"), rnd) { logs.add(it) }
        hub = TabletHub(
            CoroutineScope(Dispatchers.Unconfined),
            { _, keys -> TabletShareResult.Ready("f1", keys.size, 7) },
            { logs.add(it) },
        )
        hub.setGallery("s1", listOf(TabletItem("p:a", 5)))
        router = TabletRouter(
            auth,
            PinGuard(now = { now }),
            hub,
            { _, _, _, _ -> previewCalls.incrementAndGet(); previewResult() },
            { id -> if (id == "f1") "https://drive.example/folder/f1" else null },
            { logs.add(it) },
        )
    }

    private fun req(
        method: String,
        path: String,
        cookie: String? = null,
        host: String? = this.host,
        remote: String = ip,
        body: String? = null,
        extra: Map<String, String> = emptyMap(),
    ): TabletRequest {
        val h = HashMap<String, String>()
        if (host != null) h["host"] = host
        if (cookie != null) h["cookie"] = "tl_token=$cookie"
        h.putAll(extra)
        return TabletRequest(method, path, h, remote, body)
    }

    private fun get(path: String, cookie: String? = null) = router.handle(req("GET", path, cookie), host)

    private fun text(r: TabletResponse) = String(r.bytes, Charsets.UTF_8)

    private fun login(pin: String, remote: String = ip) =
        router.handle(req("POST", "/api/login", remote = remote, body = """{"pin":"$pin"}"""), host)

    private fun tokenFrom(r: TabletResponse): String {
        val c = r.headers["Set-Cookie"]!!
        return c.substringAfter("tl_token=").substringBefore(';')
    }

    private fun loggedIn(): String {
        val r = login(auth.state().pin)
        assertEquals(200, r.status)
        return tokenFrom(r)
    }

    @Test
    fun `host and remote ip checks run before anything else`() {
        setUp()
        assertEquals(403, router.handle(req("GET", "/", host = "evil.example"), host).status)
        assertEquals(403, router.handle(req("GET", "/", host = null), host).status)
        assertEquals(403, router.handle(req("GET", "/", remote = "8.8.8.8"), host).status)
        assertEquals(403, router.handle(req("GET", "/api/me", host = "evil.example"), host).status)
        val ok = get("/")
        assertEquals(200, ok.status)
        assertEquals("text/html; charset=utf-8", ok.contentType)
        assertTrue(text(ok).contains("/app.js"))
        assertEquals("no-cache", ok.headers["Cache-Control"])
        assertEquals(200, router.handle(req("GET", "/", remote = "127.0.0.1"), host).status)
    }

    @Test
    fun `static assets and unknown paths`() {
        setUp()
        assertEquals("application/javascript; charset=utf-8", get("/app.js").contentType)
        assertEquals("text/css; charset=utf-8", get("/app.css").contentType)
        assertEquals(200, get("/index.html").status)
        assertEquals(404, get("/khong-co").status)
        assertEquals(405, router.handle(req("DELETE", "/"), host).status)
        assertEquals(405, router.handle(req("POST", "/app.js"), host).status)
        assertEquals(405, router.handle(req("GET", "/api/login"), host).status)
    }

    @Test
    fun `login flow sets a strict http-only cookie`() {
        setUp()
        assertEquals(401, get("/api/me").status)
        val bad = login("000000".takeIf { it != auth.state().pin } ?: "000001")
        assertEquals(401, bad.status)
        assertEquals("""{"error":"Sai mã PIN"}""", text(bad))
        val ok = login(auth.state().pin)
        assertEquals(200, ok.status)
        val cookie = ok.headers["Set-Cookie"]!!
        assertTrue(cookie.contains("tl_token="))
        assertTrue(cookie.contains("HttpOnly"))
        assertTrue(cookie.contains("SameSite=Strict"))
        assertTrue(cookie.contains("Max-Age=2592000"))
        assertTrue(cookie.contains("Path=/"))
        assertEquals("no-store", ok.headers["Cache-Control"])
        assertEquals(200, get("/api/me", tokenFrom(ok)).status)
        assertEquals(401, get("/api/me", "0".repeat(32)).status)
    }

    @Test
    fun `five wrong pins lock one remote for sixty seconds`() {
        setUp()
        val wrong = if (auth.state().pin == "000000") "000001" else "000000"
        repeat(5) { assertEquals(401, login(wrong).status) }
        val locked = login(auth.state().pin)
        assertEquals(429, locked.status)
        assertTrue(text(locked).contains("thử lại sau 60 giây"))
        assertEquals("60", locked.headers["Retry-After"])
        val other = login(auth.state().pin, remote = "192.168.43.21")
        assertEquals(200, other.status)
        assertTrue(other.headers["Set-Cookie"]!!.contains("tl_token="))
        now = 60_000
        assertEquals(200, login(auth.state().pin).status)
    }

    @Test
    fun `a locked remote does not lock out a tablet that is already in`() {
        setUp()
        val token = loggedIn()
        val wrong = if (auth.state().pin == "000000") "000001" else "000000"
        repeat(5) { login(wrong, remote = "192.168.43.99") }
        assertEquals(429, login(auth.state().pin, remote = "192.168.43.99").status)
        assertEquals(200, get("/api/me", token).status)
    }

    @Test
    fun `malformed or oversized login bodies are 400`() {
        setUp()
        val big = """{"pin":"${"1".repeat(2_000)}"}"""
        assertEquals(400, router.handle(req("POST", "/api/login", body = big), host).status)
        assertEquals(400, router.handle(req("POST", "/api/login", body = "{nope"), host).status)
        assertEquals(400, router.handle(req("POST", "/api/login", body = "[]"), host).status)
        assertEquals(400, router.handle(req("POST", "/api/login", body = """{"pin":123456}"""), host).status)
        assertEquals(400, router.handle(req("POST", "/api/login", body = null), host).status)
    }

    @Test
    fun `images need a token and an item that is on screen`() {
        setUp()
        val unauth = get("/img/s1/p:a/5/s.jpg")
        assertEquals(401, unauth.status)
        assertEquals(0, previewCalls.get())
        val token = loggedIn()
        val ok = get("/img/s1/p:a/5/s.jpg", token)
        assertEquals(200, ok.status)
        assertEquals("image/jpeg", ok.contentType)
        assertEquals("no-store", ok.headers["Cache-Control"])
        assertEquals(jpeg, ok.file)
        assertEquals(200, get("/img/s1/p:a/5/l.jpg", token).status)
        assertEquals(404, get("/img/s0/p:a/5/s.jpg", token).status)
        assertEquals(404, get("/img/s1/p:a/6/s.jpg", token).status)
        assertEquals(404, get("/img/s1/p:b/5/s.jpg", token).status)
        assertEquals(404, get("/img/s1/p:a/5/x.jpg", token).status)
        assertEquals(404, get("/img/s1/p:a/x/s.jpg", token).status)
        assertEquals(404, get("/img/s1/s.jpg", token).status)
        assertEquals(2, previewCalls.get())
    }

    @Test
    fun `a missing or broken preview is 404 and an error is 500 that does not stick`() {
        setUp()
        val token = loggedIn()
        previewResult = { null }
        assertEquals(404, get("/img/s1/p:a/5/s.jpg", token).status)
        previewResult = { File(dir, "gone.jpg") }
        assertEquals(404, get("/img/s1/p:a/5/s.jpg", token).status)
        previewResult = { throw OutOfMemoryError("x") }
        val boom = get("/img/s1/p:a/5/s.jpg", token)
        assertEquals(500, boom.status)
        assertEquals("""{"error":"Lỗi máy chủ"}""", text(boom))
        previewResult = { jpeg }
        assertEquals(200, get("/img/s1/p:a/5/s.jpg", token).status)
        assertTrue(logs.any { it.contains("OutOfMemoryError") })
    }

    @Test
    fun `qr svg only for the ready share`() {
        setUp()
        val token = loggedIn()
        assertEquals(404, get("/qr/f1.svg", token).status)
        assertEquals(401, get("/qr/f1.svg").status)
        hub.onClientMessage("""{"type":"select","sessionId":"s1","keys":["p:a"]}""")
        hub.onClientMessage("""{"type":"take","sessionId":"s1"}""")
        assertEquals(ShareState.READY, hub.snapshot.value.share?.state)
        val svg = get("/qr/f1.svg", token)
        assertEquals(200, svg.status)
        assertEquals("image/svg+xml; charset=utf-8", svg.contentType)
        assertTrue(text(svg).startsWith("<svg"))
        assertEquals("no-store", svg.headers["Cache-Control"])
        assertEquals(404, get("/qr/f2.svg", token).status)
        assertEquals(404, get("/qr/f1.png", token).status)
    }

    @Test
    fun `qr is 404 when there is no link for the share`() {
        setUp()
        val token = loggedIn()
        val noLink = TabletRouter(auth, PinGuard(now = { now }), hub, { _, _, _, _ -> null }, { null }, { logs.add(it) })
        hub.onClientMessage("""{"type":"select","sessionId":"s1","keys":["p:a"]}""")
        hub.onClientMessage("""{"type":"take","sessionId":"s1"}""")
        assertEquals(404, noLink.handle(req("GET", "/qr/f1.svg", token), host).status)
    }

    @Test
    fun `ws path without an upgrade is 400`() {
        setUp()
        val token = loggedIn()
        assertEquals(400, get("/ws", token).status)
        assertEquals(401, get("/ws").status)
    }

    @Test
    fun `web socket rejection`() {
        setUp()
        val token = loggedIn()
        assertNull(router.webSocketRejection(req("GET", "/ws", token), host))
        assertEquals(401, router.webSocketRejection(req("GET", "/ws"), host)?.status)
        assertEquals(401, router.webSocketRejection(req("GET", "/ws", "f".repeat(32)), host)?.status)
        assertEquals(403, router.webSocketRejection(req("GET", "/ws", token, host = "evil.example"), host)?.status)
        assertEquals(403, router.webSocketRejection(req("GET", "/ws", token, remote = "8.8.8.8"), host)?.status)
        assertEquals(404, router.webSocketRejection(req("GET", "/khac", token), host)?.status)
        assertEquals(405, router.webSocketRejection(req("POST", "/ws", token), host)?.status)
        assertNull(router.webSocketRejection(req("GET", "/ws", token, extra = mapOf("origin" to "http://$host")), host))
        assertEquals(
            403,
            router.webSocketRejection(req("GET", "/ws", token, extra = mapOf("origin" to "http://evil.example")), host)?.status,
        )
    }

    @Test
    fun `logs never contain the pin or a token`() {
        setUp()
        val pin = auth.state().pin
        val token = loggedIn()
        val wrong = if (pin == "000000") "000001" else "000000"
        repeat(6) { login(wrong) }
        previewResult = { throw IllegalStateException("boom") }
        get("/img/s1/p:a/5/s.jpg", token)
        router.webSocketRejection(req("GET", "/ws", token), host)
        assertNotNull(logs.firstOrNull())
        for (line in logs) {
            assertFalse(line.contains(pin), line)
            assertFalse(line.contains(token), line)
            assertFalse(line.contains("tl_token"), line)
            assertFalse(line.contains("Cookie", ignoreCase = true), line)
        }
    }
}
