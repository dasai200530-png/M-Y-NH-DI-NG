package com.tetherlut.ptp

import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.job
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Kiểm tra vòng đời với luồng thật: lời gọi driver bị chặn không thể hủy được. */
class CameraControllerLifecycleTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val saved = CopyOnWriteArrayList<String>()
    private val emitted = CopyOnWriteArrayList<String>()
    private val logs = CopyOnWriteArrayList<String>()


    @AfterTest
    fun cleanup() {
        scope.coroutineContext.job.cancel()
    }


    private class CountingTransport : PtpTransport {
        private val inner = FakeTransport()
        val closes = AtomicInteger()
        override fun write(bytes: ByteArray) = inner.write(bytes)
        override fun read(maxBytes: Int, timeoutMs: Int) = inner.read(maxBytes, timeoutMs)
        override fun readEvent(timeoutMs: Int): ByteArray? = null
        override fun close() { closes.incrementAndGet() }
    }

    /** Driver có một điểm chặn trên latch. */
    private class BlockingDriver(
        override val brand: String,
        val blockIn: String,
        val failConnect: Exception? = null,
    ) : CameraDriver {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val disconnects = AtomicInteger()
        @Volatile var disconnectThread: Thread? = null
        private var served = false

        private fun maybeBlock(point: String) {
            if (point == blockIn) {
                entered.countDown()
                release.await(5, TimeUnit.SECONDS)
            }
        }

        override fun connect() {
            maybeBlock("connect")
            failConnect?.let { throw it }
        }

        override fun pendingImages(): Int {
            maybeBlock("pending")
            if ((blockIn == "download" || blockIn == "wait") && !served) { served = true; return 1 }
            return 0
        }

        override fun downloadNext(onProgress: (Long, Long) -> Unit): CapturedImage {
            maybeBlock("download")
            return CapturedImage("A.JPG", null, ByteArray(3), 1, 1, "")
        }

        override fun waitForActivity(timeoutMs: Int) { if (blockIn == "wait") maybeBlock("wait") else Thread.sleep(20) }

        override fun disconnect() {
            disconnectThread = Thread.currentThread()
            disconnects.incrementAndGet()
            finished.countDown()
        }
    }


    private fun controllerFor(vararg drivers: CameraDriver): CameraController {
        val q = ArrayDeque(drivers.toList())
        val c = CameraController(
            scope,
            { img -> saved.add(img.fileName); File("/tmp/${img.fileName}") },
            { logs.add(it) },
            lookup = { val d = q.removeFirst(); DriverLookup.Supported { _, _ -> d } },
        )
        c.received.onEach { emitted.add(it.image.fileName) }.launchIn(scope)
        return c
    }

    @Test
    fun `stop khi connect dang bi chan thi state van la Disconnected`() {
        listOf("connect", "pending", "download").forEach { point ->
            saved.clear(); emitted.clear()
            val d = BlockingDriver("X", point)
            val c = controllerFor(d)
            c.start(CountingTransport(), 1)
            assertTrue(d.entered.await(5, TimeUnit.SECONDS), point)
            c.stop()
            d.release.countDown()
            assertTrue(d.finished.await(5, TimeUnit.SECONDS), "loop phải tự gọi disconnect ($point)")
            Thread.sleep(100)
            assertEquals(CameraState.Disconnected, c.state.value, point)
            assertTrue(saved.isEmpty(), point)
            assertTrue(emitted.isEmpty(), point)
        }
    }

    @Test
    fun `start A roi start B thi A bi dong va chi B ghi state`() {
        val a = BlockingDriver("A", "connect")
        val b = BlockingDriver("B", "none")
        val c = controllerFor(a, b)
        val ta = CountingTransport()
        val tb = CountingTransport()
        c.start(ta, 1)
        assertTrue(a.entered.await(5, TimeUnit.SECONDS))
        c.start(tb, 1)
        assertEquals(1, ta.closes.get())
        a.release.countDown()
        assertTrue(a.finished.await(5, TimeUnit.SECONDS))
        Thread.sleep(200)
        assertEquals(CameraState.Connected("B"), c.state.value)
        assertEquals(0, tb.closes.get())
        c.stop()
    }

    @Test
    fun `Error roi start lai van chay`() {
        val bad = BlockingDriver("A", "none", failConnect = CameraSetupException("Bật PC Remote"))
        val good = BlockingDriver("B", "none")
        val c = controllerFor(bad, good)
        c.start(CountingTransport(), 1)
        Thread.sleep(300)
        assertEquals(CameraState.Error("Bật PC Remote"), c.state.value)
        c.start(CountingTransport(), 1)
        Thread.sleep(300)
        assertEquals(CameraState.Connected("B"), c.state.value)
        c.stop()
    }

    @Test
    fun `stop khong goi driver disconnect tren luong goi`() {
        val d = BlockingDriver("X", "connect")
        val c = controllerFor(d)
        val t = CountingTransport()
        c.start(t, 1)
        assertTrue(d.entered.await(5, TimeUnit.SECONDS))
        c.stop()
        assertEquals(0, d.disconnects.get(), "stop() không được gọi disconnect đồng bộ")
        assertEquals(1, t.closes.get())
        d.release.countDown()
        assertTrue(d.finished.await(5, TimeUnit.SECONDS))
        assertNotEquals(Thread.currentThread(), d.disconnectThread)
    }

    @Test
    fun `sau Error stop khong dong hay disconnect lan hai`() {
        val d = BlockingDriver("A", "none", failConnect = CameraSetupException("x"))
        val c = controllerFor(d)
        val t = CountingTransport()
        c.start(t, 1)
        assertTrue(d.finished.await(5, TimeUnit.SECONDS))
        Thread.sleep(100)
        c.stop()
        assertEquals(1, d.disconnects.get())
        assertEquals(1, t.closes.get())
    }

    @Test
    fun `stop trong waitForActivity khi khong co delay van disconnect dung mot lan`() {
        val d = BlockingDriver("X", "wait")
        val c = controllerFor(d)
        c.start(CountingTransport(), 1)
        assertTrue(d.entered.await(5, TimeUnit.SECONDS))
        c.stop()
        d.release.countDown()
        assertTrue(d.finished.await(5, TimeUnit.SECONDS), "driver.disconnect phải được gọi")
        Thread.sleep(200)
        assertEquals(1, d.disconnects.get())
    }
}
