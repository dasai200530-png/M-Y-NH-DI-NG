package com.tetherlut.edit.remote

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Hai máy thật sự nối TCP với nhau trên máy này. */
class RemoteLinkTest {
    private class Ear : LinkListener {
        val opened = LinkedBlockingQueue<RemoteLink>()
        val packets = LinkedBlockingQueue<Packet>()
        val closed = LinkedBlockingQueue<RemoteLink>()
        override fun onOpen(link: RemoteLink) { opened.add(link) }
        override fun onPacket(link: RemoteLink, packet: Packet) { packets.add(packet) }
        override fun onClosed(link: RemoteLink) { closed.add(link) }

        fun next(): Packet = assertNotNull(packets.poll(5, TimeUnit.SECONDS), "chờ gói quá lâu")
        fun msg(): RemoteMsg = assertIs<Packet.Control>(next()).msg
    }

    private val code = "ABCD2345"
    private val logs = java.util.Collections.synchronizedList(ArrayList<String>())
    private val camera = Ear()
    private val phone = Ear()
    private var clock = 0L
    private val host = RemoteHost("Máy quay", { code }, camera, { logs += it }, { clock })
    private val port by lazy { host.start("127.0.0.1", 0..0) }
    private fun pair(c: String = code) = RemotePair("127.0.0.1", port, c)
    private fun connect(c: String = code, ear: Ear = phone) = RemoteClient.connect(pair(c), "Máy cầm tay", ear, { logs += it })

    @AfterTest
    fun stop() {
        host.stop()
        assertFalse(logs.any { code in it }, "mã ghép không được vào log")
    }

    private fun opened(): RemoteLink = assertNotNull(camera.opened.poll(5, TimeUnit.SECONDS))

    @Test
    fun `ghep dung ma thi hai ben biet ten nhau va nhan lenh`() {
        val link = connect()
        val back = opened()
        assertEquals("Máy quay", link.peerName)
        assertEquals("Máy cầm tay", back.peerName)
        link.send(RemoteMsg.Shutter(3))
        assertEquals(RemoteMsg.Shutter(3), camera.msg())
        back.send(RemoteMsg.Status(CamStatus(ready = true, zoom = 2f)))
        assertEquals(RemoteMsg.Status(CamStatus(ready = true, zoom = 2f)), phone.msg())
    }

    @Test
    fun `sai ma thi bi tu choi va may chup khong nhan lenh nao`() {
        assertFailsWith<WrongCodeException> { connect("ABCD2346") }
        assertNull(camera.opened.poll(200, TimeUnit.MILLISECONDS))
        connect().close() // mã đúng vẫn vào được
        opened()
    }

    @Test
    fun `do ma nhieu lan thi bi khoa mot luc`() {
        repeat(RemoteHost.MAX_FAILURES) { assertFailsWith<WrongCodeException> { connect("ABCD2346") } }
        val until = System.nanoTime() + 5_000_000_000
        while (logs.none { "tạm khóa" in it } && System.nanoTime() < until) Thread.sleep(5)
        assertFailsWith<IOException> { connect() }
        clock += RemoteHost.LOCK_MS
        connect()
        opened()
    }

    @Test
    fun `noi khong phai app nay thi bao ro`() {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { s ->
            Thread { s.accept().use { it.getOutputStream().write("HTTP/1.1 400 Bad Request\r\n\r\n".toByteArray()); Thread.sleep(300) } }.start()
            assertFailsWith<NotOurAppException> {
                RemoteClient.connect(RemotePair("127.0.0.1", s.localPort, code), "x", phone, {})
            }
        }
    }

    @Test
    fun `thu lan luot cac cach mo socket`() {
        port
        val link = RemoteClient.connect(pair(), "x", phone, {}, listOf({ throw IOException("mạng này hỏng") }, { Socket() }))
        assertTrue(link.isOpen)
        assertFailsWith<IOException> { RemoteClient.connect(pair(), "x", phone, {}, emptyList()) }
    }

    @Test
    fun `mang yeu thi bo khung cu chi giu khung moi nhat`() {
        connect()
        val back = opened()
        repeat(2) { back.offerFrame(byteArrayOf(it.toByte())) ; phone.next() }
        // Hai khung chưa được báo đã hiện: khung sau chỉ nằm chờ, khung mới đè khung cũ.
        assertFalse(back.wantsFrame)
        back.offerFrame(byteArrayOf(8))
        back.offerFrame(byteArrayOf(9))
        assertNull(phone.packets.poll(200, TimeUnit.MILLISECONDS))
    }

    @Test
    fun `khung duoc bao da hien thi khung cho duoc gui tiep`() {
        val link = connect()
        val back = opened()
        repeat(2) { back.offerFrame(byteArrayOf(it.toByte())) ; phone.next() }
        back.offerFrame(byteArrayOf(9))
        link.send(RemoteMsg.FrameAck(1))
        val f = assertIs<Packet.Frame>(phone.next())
        assertEquals(3, f.id)
        assertContentEquals(byteArrayOf(9), f.jpeg)
    }

    @Test
    fun `tep lon toi noi nguyen ven va lenh chen duoc vao giua`() {
        val link = connect()
        val back = opened()
        val data = Random(1).nextBytes(12_000_000)
        back.sendFile("a", data.size.toLong()) { ByteArrayInputStream(data) }
        assertEquals(RemoteMsg.FileStart("a", data.size.toLong()), phone.msg())
        back.send(RemoteMsg.Status(CamStatus(recording = true)))
        val got = ByteArrayOutputStream()
        var statusAt = -1
        while (true) {
            when (val p = phone.next()) {
                is Packet.Chunk -> got.write(p.bytes)
                is Packet.Control -> if (p.msg is RemoteMsg.Status) statusAt = got.size() else {
                    assertEquals(RemoteMsg.FileEnd("a", true), p.msg)
                    break
                }
                else -> error("gói lạ")
            }
        }
        assertContentEquals(data, got.toByteArray())
        assertTrue(statusAt in 0 until data.size, "lệnh phải tới trước khi hết tệp")
        assertTrue(link.isOpen)
    }

    @Test
    fun `khong doc duoc tep thi bao loi chu khong ngat`() {
        connect()
        val back = opened()
        back.sendFile("a", 10) { throw IOException("mất") }
        assertEquals(RemoteMsg.FileEnd("a", false), phone.msg())
        back.sendPreview("b", byteArrayOf(1, 2))
        val p = assertIs<Packet.Preview>(phone.next())
        assertEquals("b", p.shotId)
        assertContentEquals(byteArrayOf(1, 2), p.jpeg)
    }

    @Test
    fun `im lang lau van khong bi coi la mat mang`() {
        val link = connect()
        val back = opened()
        // Kẹt ack: khung cuối nằm chờ mãi, vẫn phải có tín hiệu sống.
        repeat(3) { back.offerFrame(byteArrayOf(1)) }
        Thread.sleep(RemoteLink.DEAD_MS + 1_000L)
        assertTrue(link.isOpen)
        assertTrue(back.isOpen)
    }

    @Test
    fun `noi lai thi may cu bi thay`() {
        connect()
        val first = opened()
        val again = Ear()
        connect(ear = again)
        val second = opened()
        assertEquals(first, camera.closed.poll(5, TimeUnit.SECONDS))
        assertNotNull(phone.closed.poll(5, TimeUnit.SECONDS))
        second.send(RemoteMsg.Problem("x"))
        assertEquals(RemoteMsg.Problem("x"), again.msg())
    }

    @Test
    fun `may chup tat thi may cam tay biet dung mot lan`() {
        val link = connect()
        opened()
        host.stop()
        assertEquals(link, phone.closed.poll(5, TimeUnit.SECONDS))
        link.close()
        assertNull(phone.closed.poll(100, TimeUnit.MILLISECONDS))
        assertFalse(link.isOpen)
        assertFailsWith<IOException> { connect() }
    }

    @Test
    fun `goi bi sua tren duong truyen thi ngat`() {
        // Đứng giữa hai máy và lật một bit sau lời chào.
        val flips = AtomicInteger()
        val armed = AtomicBoolean()
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { mid ->
            Thread {
                val a = mid.accept()
                val b = Socket("127.0.0.1", port)
                fun pump(from: Socket, to: Socket, bad: Boolean) = Thread {
                    try {
                        val buf = ByteArray(4096)
                        while (true) {
                            val n = from.getInputStream().read(buf)
                            if (n < 0) break
                            if (bad && armed.get() && flips.getAndIncrement() == 0) buf[n - 1] = (buf[n - 1].toInt() xor 1).toByte()
                            to.getOutputStream().write(buf, 0, n)
                        }
                    } catch (_: IOException) {
                    }
                    a.close(); b.close()
                }.start()
                pump(a, b, true)
                pump(b, a, false)
            }.start()
            val link = RemoteClient.connect(RemotePair("127.0.0.1", mid.localPort, code), "Máy cầm tay có tên khá dài", phone, {})
            opened()
            armed.set(true)
            repeat(3) { link.send(RemoteMsg.Shutter(0)); Thread.sleep(30) }
            assertNotNull(camera.closed.poll(5, TimeUnit.SECONDS))
            assertEquals(0, camera.packets.size)
        }
    }
}
