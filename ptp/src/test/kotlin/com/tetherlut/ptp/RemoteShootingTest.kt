package com.tetherlut.ptp

import com.tetherlut.ptp.sony.SonyDriver
import com.tetherlut.ptp.sony.sonyLiveJpeg
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest

/** Bấm máy từ xa: driver Sony và vòng lặp máy ảnh nói chuyện với một máy Sony giả. */
@OptIn(ExperimentalCoroutinesApi::class)
class RemoteShootingTest {
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1, 2, 3, 0xFF.toByte(), 0xD9.toByte())
    private val photo = jpeg + ByteArray(900_000) { (it % 120).toByte() }
    private val cam = FakeSonyCamera(photo, jpeg)
    private val logs = mutableListOf<String>()

    private var now = 0L
    private fun driver() = SonyDriver(PtpSession(cam) { logs += it }, { logs += it }, { now }, { now += it }).apply { connect(); begin() }

    @Test
    fun `chup nhan nua nut roi nhan het va nha ca hai`() {
        assertTrue(driver().shoot())
        assertEquals(listOf("D2C1=2", "D2C2=2", "D2C2=1", "D2C1=1"), cam.buttons)
    }

    @Test
    fun `khong lay duoc net thi van nha nut trong khoang mot giay`() {
        cam.focusResult = 1
        val d = driver()
        val t = now
        assertFalse(d.shoot())
        assertTrue(cam.held.isEmpty())
        assertTrue(now - t in 1_000..1_100, "$now")
        assertEquals(1, d.pendingImages(), "ưu tiên nhả màn trập thì vẫn có ảnh")
    }

    @Test
    fun `lay net tay thi khong cho net`() {
        cam.focusMode = 1
        cam.focusResult = 1
        val d = driver()
        val t = now
        assertTrue(d.shoot())
        assertEquals(t, now)
    }

    @Test
    fun `may bao khong net thi nha nut ngay`() {
        cam.focusResult = 3
        val d = driver()
        val t = now
        assertFalse(d.shoot())
        assertTrue(now - t < 100)
        assertEquals(0, d.pendingImages())
    }

    @Test
    fun `may anh ban thi bam lai, loi khac thi van nha nut`() {
        cam.busyButtons = 3
        val d = driver()
        d.shoot()
        assertEquals(4, cam.buttons.size)
        assertTrue(cam.held.isEmpty())
    }

    @Test
    fun `nut quay kieu giu va kieu doi deu bat dau va dung duoc`() {
        for (style in MovieButton.entries) {
            val c = FakeSonyCamera(photo, jpeg).apply { movieButton = style }
            val d = SonyDriver(PtpSession(c) { }, { }, { now }, { now += it }).apply { connect(); begin() }
            assertTrue(d.record(true), "$style")
            assertTrue(c.recording, "$style")
            assertEquals(true, d.look.recording)
            assertTrue(d.record(true), "bấm lại khi đang quay không được làm gì")
            assertTrue(c.recording, "$style")
            assertTrue(d.record(false), "$style")
            assertFalse(c.recording, "$style")
        }
    }

    @Test
    fun `quay lai lan hai va dung quay da bam tren than may`() {
        cam.movieButton = MovieButton.TOGGLE
        val d = driver()
        repeat(2) {
            assertTrue(d.record(true))
            assertTrue(cam.recording)
            assertTrue(d.record(false))
            assertFalse(cam.recording)
        }
        cam.pressMovieOnBody()
        d.pendingImages()
        assertEquals(true, d.look.recording)
        assertTrue(d.record(false))
        assertFalse(cam.recording)
    }

    @Test
    fun `may khong bao dang quay thi bam mot lan, khong bam bua`() {
        cam.reportsMovieState = false
        val d = driver()
        assertTrue(d.record(true))
        assertTrue(d.record(false))
        assertEquals(listOf("D2C8=2", "D2C8=1"), cam.buttons)
        assertNull(d.look.recording)
    }

    @Test
    fun `quyen uu tien duoc dat khi dieu khien va tra lai khi thoi`() {
        cam.priority = 0
        val d = driver()
        assertEquals(1, cam.priority)
        d.end()
        assertEquals(0, cam.priority)
    }

    @Test
    fun `may doi cu khong co quyen uu tien thi khong dung toi`() {
        driver().end()
        assertNull(cam.priority)
    }

    @Test
    fun `doc tinh trang may anh`() {
        cam.program = 0x8053
        cam.saveDestination = 0x10
        assertEquals(CameraLook(recording = false, movieDial = true, cardOnly = true, battery = 64), driver().look)
    }

    @Test
    fun `khung hinh lay dung theo vi tri ghi o dau goi, khong bi FF D8 gia lua`() {
        assertContentEquals(jpeg, driver().liveFrame())
    }

    @Test
    fun `goi khung hinh hong`() {
        assertNull(sonyLiveJpeg(ByteArray(0)))
        assertNull(sonyLiveJpeg(ByteArray(300)))
        assertNull(sonyLiveJpeg(ByteArray(8) { -1 }))
        // Đầu gói vô nghĩa thì tự tìm chỗ JPEG bắt đầu.
        assertContentEquals(jpeg, sonyLiveJpeg(ByteArray(40) { 0x7F } + jpeg))
        // Cỡ ghi lớn hơn gói thì lấy tới hết gói.
        assertContentEquals(jpeg, sonyLiveJpeg(byteArrayOf(8, 0, 0, 0, 99, 0, 0, 0) + jpeg))
    }

    @Test
    fun `hoi qua nhanh bi tu choi thi khong co khung chu khong loi, va log khong ngap`() {
        cam.refusesHalfOfLive = true
        val d = driver()
        val before = logs.size
        val got = (1..100).count { d.liveFrame() != null }
        assertEquals(50, got)
        assertEquals(1, logs.size - before, logs.drop(before).take(5).toString())
    }

    // --- Vòng lặp máy ảnh ---

    private class Watcher : RemoteListener {
        var frames = 0
        val looks = mutableListOf<CameraLook>()
        var unsupported: String? = null
        override fun onFrame(jpeg: ByteArray) { frames++ }
        override fun onLook(look: CameraLook) { looks += look }
        override fun onUnsupported(brand: String) { unsupported = brand }
    }

    private fun TestScope.controller(lookup: (Int) -> DriverLookup) =
        CameraController(backgroundScope, { File("/tmp/${it.fileName}") }, { logs += it }, { testScheduler.currentTime }, lookup)

    private fun sony(c: TestScope) = { _: Int ->
        DriverLookup.Supported { s, l -> SonyDriver(s, l, { c.testScheduler.currentTime }, { }) }
    }

    @Test
    fun `vong lap gui khung hinh, bam may va van nhan anh`() = runTest {
        val c = controller(sony(this))
        val got = mutableListOf<ReceivedImage>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { c.received.collect { got += it } }
        val w = Watcher()
        assertFalse(c.remote { }, "chưa có máy ảnh")
        c.start(cam, 0x054C)
        advanceTimeBy(1_100)
        assertEquals(0, cam.liveServed, "chưa ai xem thì không lấy khung hình")

        c.startRemote(w)
        advanceTimeBy(2_000)
        assertTrue(w.frames in 30..50, "frames=${w.frames}")
        assertTrue(w.looks.size in 6..11, "looks=${w.looks.size}")
        val quiet = logs.size
        advanceTimeBy(5_000)
        assertTrue(logs.size - quiet < 5, "log ngập: ${logs.drop(quiet).take(8)}")

        assertTrue(c.remote { it.shoot() })
        advanceTimeBy(500)
        assertEquals(1, got.size)
        assertContentEquals(photo, got[0].image.bytes)
        cam.pressOnBody()
        advanceTimeBy(500)
        assertEquals(2, got.size, "chụp bằng nút trên máy ảnh cũng phải nhận")
        val frames = w.frames
        advanceTimeBy(1_000)
        assertTrue(w.frames > frames, "nhận ảnh xong phải có khung hình trở lại")
    }

    @Test
    fun `thoi dieu khien thi van lam not lenh dung quay roi ve vong nhan anh thuong`() = runTest {
        val c = controller(sony(this))
        val w = Watcher()
        c.startRemote(w)
        c.start(cam, 0x054C)
        advanceTimeBy(500)
        c.remote { it.record(true) }
        advanceTimeBy(300)
        assertTrue(cam.recording)
        c.stopRemote(w)
        advanceTimeBy(1_000)
        assertTrue(cam.recording, "app bị che thì máy ảnh vẫn quay")
        // Rời màn sau khi đã thôi xem: lệnh dừng vẫn phải tới máy ảnh.
        c.remote { it.record(false) }
        advanceTimeBy(700)
        assertFalse(cam.recording)
        val served = cam.liveServed
        advanceTimeBy(3_000)
        assertEquals(served, cam.liveServed)
        assertEquals(CameraState.Connected("Sony"), c.state.value)
    }

    @Test
    fun `man cu dong muon khong tat nham man moi`() = runTest {
        val c = controller(sony(this))
        val old = Watcher()
        val new = Watcher()
        c.start(cam, 0x054C)
        c.startRemote(old)
        advanceTimeBy(300)
        c.startRemote(new)
        c.stopRemote(old)
        advanceTimeBy(500)
        assertTrue(new.frames > 0)
    }

    @Test
    fun `lenh bi may anh tu choi khong lam rot ket noi`() = runTest {
        val c = controller(sony(this))
        val w = Watcher()
        c.startRemote(w)
        c.start(cam, 0x054C)
        advanceTimeBy(500)
        c.remote { throw PtpException(0x2002, 0x9207) }
        advanceTimeBy(500)
        assertEquals(CameraState.Connected("Sony"), c.state.value)
        cam.close()
        advanceTimeBy(500)
        assertTrue(c.state.value is CameraState.Error)
        assertFalse(c.remote { })
    }

    @Test
    fun `hang chua ho tro thi bao mot lan va van nhan anh`() = runTest {
        var waits = 0
        val d = object : CameraDriver {
            override val brand = "Canon"
            override fun connect() = Unit
            override fun pendingImages() = 0
            override fun downloadNext(onProgress: (Long, Long) -> Unit): CapturedImage = error("không dùng")
            override fun waitForActivity(timeoutMs: Int) { waits++ }
            override fun disconnect() = Unit
        }
        val c = controller { DriverLookup.Supported { _, _ -> d } }
        val w = Watcher()
        c.startRemote(w)
        c.start(cam, 1)
        advanceTimeBy(3_000)
        assertEquals("Canon", w.unsupported)
        assertTrue(waits in 5..7)
    }
}
