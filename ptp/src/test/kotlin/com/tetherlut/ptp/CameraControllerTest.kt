package com.tetherlut.ptp

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CameraControllerTest {
    private class W {
        val out = ByteArrayOutputStream()
        fun u8(v: Int) = apply { out.write(v) }
        fun u16(v: Int) = apply { out.write(ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v.toShort()).array()) }
        fun u32(v: Long) = apply { out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v.toInt()).array()) }
        fun u64(v: Long) = apply { out.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array()) }
        fun str(s: String) = apply {
            if (s.isEmpty()) { out.write(0); return@apply }
            out.write(s.length + 1)
            out.write(s.toByteArray(Charsets.UTF_16LE))
            out.write(byteArrayOf(0, 0))
        }
        fun bytes() = out.toByteArray()
    }

    private fun objectInfo(name: String) = W()
        .u32(0x10001).u16(0x3801).u16(0).u32(1000)
        .u16(0x3801).u32(5000).u32(160).u32(120)
        .u32(6000).u32(4000).u32(24).u32(0).u16(0).u32(0).u32(1)
        .str(name).str("20261210T101500").str("").str("")
        .bytes()

    private fun props(d215: Int) = W().u64(1).u16(0xD215).u16(4).u8(1).u8(1).u16(0).u16(d215).u8(0).bytes()

    private fun FakeTransport.connectOk() {
        enqueueResponse(0x2001, 0)
        for (tid in 1..4) enqueueResponse(0x2001, tid)
    }

    private fun FakeTransport.deviceInfo(tid: Int) {
        enqueueData(0x1001, tid, ByteArray(2))
        enqueueResponse(0x2001, tid)
    }

    private fun FakeTransport.pending(tid: Int, raw: Int) {
        enqueueData(0x9209, tid, props(raw))
        enqueueResponse(0x2001, tid)
    }

    private fun FakeTransport.download(tid: Int, name: String, jpeg: ByteArray) {
        enqueueData(0x1008, tid, objectInfo(name))
        enqueueResponse(0x2001, tid)
        enqueueData(0x1009, tid + 1, jpeg, chunkSize = 1500)
        enqueueResponse(0x2001, tid + 1)
    }

    private class Env(scope: TestScope, lookup: ((Int) -> DriverLookup)? = null) {
        val events = mutableListOf<String>()
        val logs = mutableListOf<String>()
        val sink = ImageSink { img -> events.add("save ${img.fileName}"); File("/tmp/${img.fileName}") }
        val controller = if (lookup == null) {
            CameraController(scope, sink, { logs.add(it) }, { scope.testScheduler.currentTime })
        } else {
            CameraController(scope, sink, { logs.add(it) }, { scope.testScheduler.currentTime }, lookup)
        }
    }

    private class FakeDriver(
        val onConnect: () -> Unit = {},
        val onPending: () -> Int = { 0 },
        val onWait: () -> Unit = {},
    ) : CameraDriver {
        override val brand = "Fake"
        var connects = 0
        var waits = 0
        var disconnected = false
        override fun connect() { connects++; onConnect() }
        override fun pendingImages() = onPending()
        override fun downloadNext(onProgress: (Long, Long) -> Unit): CapturedImage = error("unused")
        override fun waitForActivity(timeoutMs: Int) { waits++; onWait() }
        override fun disconnect() { disconnected = true }
    }

    private fun fakeLookup(d: CameraDriver): (Int) -> DriverLookup = { DriverLookup.Supported { _, _ -> d } }

    @Test
    fun `vong nhan anh`() = runTest {
        val env = Env(this)
        val ft = FakeTransport()
        ft.connectOk()
        ft.deviceInfo(5); ft.pending(6, 0x8001)
        ft.download(7, "DSC00001.JPG", ByteArray(5000) { it.toByte() })
        ft.pending(9, 0)
        ft.pending(10, 0)
        val states = mutableListOf<CameraState>()
        val got = mutableListOf<ReceivedImage>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { env.controller.state.collect { states.add(it) } }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            env.controller.received.collect { env.events.add("emit ${it.image.fileName}"); got.add(it) }
        }
        env.controller.start(ft, 0x054C)
        runCurrent()
        assertEquals(1, got.size)
        assertEquals(listOf("save DSC00001.JPG", "emit DSC00001.JPG"), env.events)
        val kinds = mutableListOf<String?>()
        states.forEach { s -> val k = s::class.simpleName; if (kinds.lastOrNull() != k) kinds.add(k) }
        assertEquals(listOf<String?>("Disconnected", "Connecting", "Connected", "Receiving", "Connected"), kinds, env.logs.toString())
        assertTrue(states.any { it is CameraState.Receiving && it.total == 5000L && it.done > 0 })
        assertEquals(CameraState.Connected("Sony"), env.controller.state.value)
        env.controller.stop()
        assertEquals(CameraState.Disconnected, env.controller.state.value)
        assertTrue(ft.closed)
    }

    @Test
    fun `transport loi giua GetObject`() = runTest {
        val env = Env(this)
        val ft = FakeTransport()
        ft.connectOk()
        ft.deviceInfo(5); ft.pending(6, 0x8001)
        ft.download(7, "DSC00001.JPG", ByteArray(5000))
        ft.throwAtRead = 14
        env.controller.start(ft, 0x054C)
        runCurrent()
        assertEquals(CameraState.Error("Mất kết nối máy ảnh – kiểm tra cáp và OTG"), env.controller.state.value)
        assertTrue(env.events.isEmpty())
        assertTrue(ft.closed)
        assertTrue(env.logs.isNotEmpty())
    }

    @Test
    fun `loi cai dat may anh chi thu mot lan`() = runTest {
        val d = FakeDriver(onConnect = { throw CameraSetupException("Bật PC Remote") })
        val env = Env(this, fakeLookup(d))
        val ft = FakeTransport()
        env.controller.start(ft, 1)
        advanceTimeBy(10_000)
        assertEquals(CameraState.Error("Bật PC Remote"), env.controller.state.value)
        assertEquals(1, d.connects)
        assertTrue(d.disconnected)
        assertTrue(ft.closed)
    }

    @Test
    fun `PtpException sau connect va loi khac`() = runTest {
        val d = FakeDriver(onPending = { throw PtpException(0x2002, 0x9209) })
        val env = Env(this, fakeLookup(d))
        env.controller.start(FakeTransport(), 1)
        runCurrent()
        assertEquals(CameraState.Error("Lỗi máy ảnh (mã 0x2002) – rút cáp và cắm lại"), env.controller.state.value)

        val d2 = FakeDriver(onPending = { throw IllegalStateException("boom") })
        val env2 = Env(this, fakeLookup(d2))
        env2.controller.start(FakeTransport(), 1)
        runCurrent()
        assertEquals(CameraState.Error("Lỗi không xác định – xem log"), env2.controller.state.value)
        assertTrue(env2.logs.any { it.contains("boom") })
    }

    private class BusyDriver(val busyTimes: Int, val failIn: String) : CameraDriver {
        override val brand = "Fake"
        var failures = 0
        var delivered = false
        var downloaded = 0
        private fun maybeBusy(where: String) {
            if (where == failIn && failures < busyTimes) { failures++; throw PtpException(0x2019, 0x9209) }
        }
        override fun connect() {}
        override fun pendingImages(): Int { maybeBusy("pending"); return if (delivered) 0 else 1 }
        override fun downloadNext(onProgress: (Long, Long) -> Unit): CapturedImage {
            maybeBusy("download")
            delivered = true
            downloaded++
            return CapturedImage("A.JPG", null, ByteArray(3), 1, 1, "")
        }
        override fun waitForActivity(timeoutMs: Int) { maybeBusy("wait") }
        override fun disconnect() {}
    }

    @Test
    fun `DeviceBusy hai lan roi thanh cong thi van nhan anh, khong Error`() = runTest {
        listOf("pending", "download", "wait").forEach { where ->
            val d = BusyDriver(2, where)
            val env = Env(this, fakeLookup(d))
            val got = mutableListOf<ReceivedImage>()
            val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { env.controller.received.collect { got.add(it) } }
            env.controller.start(FakeTransport(), 1)
            advanceTimeBy(3000)
            assertEquals(1, got.size, where)
            assertTrue(env.controller.state.value !is CameraState.Error, "$where: ${env.controller.state.value}")
            assertTrue(env.logs.count { it.contains("0x2019") && it.contains("thử lại") } >= 2, env.logs.toString())
            env.controller.stop()
            job.cancel()
        }
    }

    @Test
    fun `DeviceBusy qua 5 lan thi moi la Error`() = runTest {
        val d = BusyDriver(100, "pending")
        val env = Env(this, fakeLookup(d))
        env.controller.start(FakeTransport(), 1)
        advanceTimeBy(5000)
        assertEquals(CameraState.Error("Lỗi máy ảnh (mã 0x2019) – rút cáp và cắm lại"), env.controller.state.value)
        assertEquals(6, d.failures)
    }

    @Test
    fun `DeviceBusy khi connect khong thu lai`() = runTest {
        var connects = 0
        val d = FakeDriver(onConnect = { connects++; throw PtpException(0x2019, 0x1002) })
        val env = Env(this, fakeLookup(d))
        env.controller.start(FakeTransport(), 1)
        advanceTimeBy(5000)
        assertEquals(1, connects)
        assertTrue(env.controller.state.value is CameraState.Error)
    }

    @Test
    fun `sau connect goi GetDeviceInfo best-effort va ghi log`() = runTest {
        val d = FakeDriver()
        val env = Env(this, fakeLookup(d))
        env.controller.start(FakeTransport(), 1)
        runCurrent()
        assertTrue(env.logs.any { it.contains("GetDeviceInfo") }, env.logs.toString())
        assertEquals(CameraState.Connected("Fake"), env.controller.state.value)
        env.controller.stop()
    }

    @Test
    fun `hang khong ho tro`() = runTest {
        val env = Env(this)
        val ft = FakeTransport()
        env.controller.start(ft, 0x1234)
        runCurrent()
        assertEquals(CameraState.Error("Thiết bị này không phải máy ảnh được hỗ trợ"), env.controller.state.value)
        assertTrue(ft.closed)
    }

    @Test
    fun `stop dong transport va driver`() = runTest {
        val d = FakeDriver()
        val env = Env(this, fakeLookup(d))
        val ft = FakeTransport()
        env.controller.start(ft, 1)
        runCurrent()
        assertEquals(CameraState.Connected("Fake"), env.controller.state.value)
        env.controller.stop()
        assertEquals(CameraState.Disconnected, env.controller.state.value)
        assertTrue(ft.closed)
        runCurrent()
        assertTrue(d.disconnected)
        advanceTimeBy(5000)
        assertEquals(CameraState.Disconnected, env.controller.state.value)
    }

    @Test
    fun `khong quay vong khi waitForActivity tra ve ngay`() = runTest {
        val d = FakeDriver()
        val env = Env(this, fakeLookup(d))
        env.controller.start(FakeTransport(), 1)
        advanceTimeBy(2000)
        runCurrent()
        assertTrue(d.waits in 4..6, "waits=${d.waits}, t=$currentTime")
        env.controller.stop()
    }
}
