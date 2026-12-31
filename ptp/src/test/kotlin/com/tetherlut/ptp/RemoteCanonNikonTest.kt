package com.tetherlut.ptp

import com.tetherlut.ptp.canon.CanonEosDriver
import com.tetherlut.ptp.canon.CanonFocus
import com.tetherlut.ptp.canon.canonLiveJpeg
import com.tetherlut.ptp.canon.parseCanonChanges
import com.tetherlut.ptp.nikon.NikonDriver
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest

/** Bấm máy từ xa trên Canon EOS và Nikon, với máy ảnh giả làm theo libgphoto2. */
@OptIn(ExperimentalCoroutinesApi::class)
class RemoteCanonNikonTest {
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1, 2, 3, 0xFF.toByte(), 0xD9.toByte())
    private val photo = jpeg + ByteArray(700_000) { (it % 120).toByte() }
    private val logs = mutableListOf<String>()
    private var now = 0L

    private fun canon(c: FakeCanonCamera) = CanonEosDriver(PtpSession(c) { logs += it }, { now }, { logs += it }, { now += it }).apply { connect() }
    private fun nikon(c: FakeNikonCamera) = NikonDriver(PtpSession(c) { logs += it }, { now }, { logs += it }, { now += it }).apply { connect() }

    // --- Canon ---

    @Test
    fun `Canon mo khung hinh, chup du nua nut roi het nut, tra lai cai dat`() {
        val c = FakeCanonCamera(photo, jpeg)
        val d = canon(c)
        d.begin()
        assertEquals(2, c.props[0xD1B0])
        assertEquals(1, c.props[0xD1B1])
        assertContentEquals(jpeg, d.liveFrame())
        assertEquals(CameraLook(recording = false, battery = 75), d.look)
        assertTrue(d.shoot())
        assertEquals(listOf("1+", "2+", "2-", "1-"), c.pressed)
        d.waitForActivity(5)
        now += 3_000
        assertEquals(1, d.pendingImages())
        assertEquals("IMG_0001.JPG", d.downloadNext { _, _ -> }.fileName)
        d.end()
        assertEquals(0, c.props[0xD1B0])
        assertEquals(0, c.props[0xD1B1])
    }

    @Test
    fun `Canon khong net thi khong chup va nha nut`() {
        val c = FakeCanonCamera(photo, jpeg).apply { focusWorks = false }
        val d = canon(c).apply { begin() }
        val t = now
        assertFalse(d.shoot())
        assertTrue(c.held.isEmpty())
        assertEquals(0, c.shots)
        assertTrue(now - t < 200)
    }

    @Test
    fun `Canon khong bao ket qua lay net thi cho hai giay roi van chup`() {
        val c = FakeCanonCamera(photo, jpeg).apply { focusWorks = null }
        val d = canon(c).apply { begin() }
        val t = now
        assertTrue(d.shoot())
        assertEquals(1, c.shots)
        assertTrue(now - t in 2_000..2_100)
    }

    @Test
    fun `Canon lay net tay chi cho mot phan muoi giay`() {
        val c = FakeCanonCamera(photo, jpeg).apply { focusWorks = null; focusMode = 3 }
        val d = canon(c).apply { begin() }
        val t = now
        assertTrue(d.shoot())
        assertTrue(now - t <= 120)
    }

    @Test
    fun `Canon doi cu dung mot lenh chup`() {
        val c = FakeCanonCamera(photo, jpeg).apply { hasHalfPress = false }
        val d = canon(c).apply { begin() }
        assertTrue(d.shoot())
        assertEquals(1, c.shots)
        c.focusWorks = false
        assertFalse(d.shoot())
    }

    @Test
    fun `Canon EOS M doi che do ket noi, nhan thang het nut va tra lai`() {
        val c = FakeCanonCamera(photo, jpeg, "Canon EOS M50")
        val d = canon(c).apply { begin() }
        assertEquals(0x15 to 2, c.remoteMode to c.eventMode)
        assertContentEquals(jpeg, d.liveFrame())
        assertTrue(d.shoot())
        assertEquals(listOf("3+", "3-"), c.pressed)
        c.focusWorks = false
        assertFalse(d.shoot())
        assertTrue(c.held.isEmpty())
        d.end()
        assertEquals(1 to 1, c.remoteMode to c.eventMode)
        assertEquals(0, c.props[0xD1B0])
    }

    @Test
    fun `Canon quay va dung, ke ca khi bam tren than may`() {
        val c = FakeCanonCamera(photo, jpeg)
        val d = canon(c).apply { begin() }
        assertTrue(d.record(true))
        assertTrue(c.recording)
        assertContentEquals(jpeg, d.liveFrame(), "đang quay thì khung hình là loại 9")
        d.end()
        assertTrue(c.recording, "app bị che thì không được làm dừng quay")
        d.begin()
        assertTrue(d.record(false))
        assertFalse(c.recording)
        d.end()
        assertEquals(0, c.props[0xD1B0], "phải nhớ giá trị gốc qua hai lần mở")
        c.pressMovieOnBody()
        d.begin()
        assertEquals(true, d.look.recording)
    }

    @Test
    fun `Canon can gat cong tac quay thi app gat giup va tra lai`() {
        val c = FakeCanonCamera(photo, jpeg).apply { needsMovieSwitch = true }
        val d = canon(c).apply { begin() }
        assertTrue(d.record(true))
        assertTrue(c.movieSwitch)
        assertTrue(d.record(false))
        assertFalse(c.movieSwitch)
    }

    @Test
    fun `Canon tu choi quay thi noi ly do`() {
        val c = FakeCanonCamera(photo, jpeg).apply { refusesMovie = true }
        val d = canon(c).apply { begin() }
        assertFalse(d.record(true))
        assertFalse(c.movieSwitch)
        assertNotNull(d.look.problemVi)
        assertEquals(false, d.look.recording)
    }

    @Test
    fun `Canon doc su kien hong khong loi`() {
        val none = parseCanonChanges(ByteArray(0), 17)
        assertEquals(0, none.props.size)
        for (n in 1..60) parseCanonChanges(ByteArray(n) { 0xC1.toByte() }, 17)
        // OLCInfo bị cắt cụt giữa mục.
        val cut = byteArrayOf(18, 0, 0, 0, 0xA5.toByte(), 0xC1.toByte(), 0, 0, 14, 0, 0, 0, 0, 1, 0, 0, 0, 0)
        assertNull(parseCanonChanges(cut, 17).focus)
        assertNull(canonLiveJpeg(byteArrayOf(100, 0, 0, 0, 1, 0, 0, 0)))
        assertNull(canonLiveJpeg(ByteArray(64)))
    }

    @Test
    fun `Canon vung net duoc chon nghia la da net`() {
        // 9 vùng nét, chỉ vùng số 8 (bit đầu của byte cờ thứ hai) được chọn.
        fun info(flags: ByteArray): ByteArray {
            val body = ByteArray(20 + 9 * 8) + flags
            body[8] = 9
            body[10] = 9
            val size = 12 + body.size
            return byteArrayOf(size.toByte(), 0, 0, 0, 0x89.toByte(), 0xC1.toByte(), 0, 0, 0xD3.toByte(), 0xD1.toByte(), 0, 0) + body
        }
        assertEquals(CanonFocus.SETTLED, parseCanonChanges(info(byteArrayOf(0, 1)), 0).focus)
        assertNull(parseCanonChanges(info(byteArrayOf(0, 0)), 0).focus)
        assertNull(parseCanonChanges(info(byteArrayOf(0, 2)), 0).focus, "bit thừa sau vùng cuối không tính")
    }

    // --- Nikon ---

    @Test
    fun `Nikon mo khung hinh, lay net roi chup vao the, tat khi thoi`() {
        val c = FakeNikonCamera(photo, jpeg)
        val d = nikon(c).apply { begin() }
        assertFalse(c.locked, "máy chịu mở bình thường thì không khóa nút trên thân máy")
        assertContentEquals(jpeg, d.liveFrame())
        assertEquals(CameraLook(recording = false, battery = 80), d.look)
        c.commands.clear()
        assertTrue(d.shoot())
        assertTrue(c.commands.indexOf(PtpCodes.NIKON_AF_DRIVE) in 0 until c.commands.indexOf(PtpCodes.NIKON_CAPTURE_REC_IN_MEDIA))
        d.waitForActivity(5)
        now += 3_000
        assertEquals(1, d.pendingImages())
        assertEquals("DSC_0001.JPG", d.downloadNext { _, _ -> }.fileName)
        d.end()
        assertFalse(c.liveOn)
    }

    @Test
    fun `Nikon kho tinh thi doi noi ghi va chiem quyen, xong tra lai`() {
        val c = FakeNikonCamera(photo, jpeg).apply { picky = true }
        val d = nikon(c).apply { begin() }
        assertNotNull(d.liveFrame())
        assertEquals(0, c.media, "ảnh phải vào thẻ")
        d.end()
        assertFalse(c.locked)
    }

    @Test
    fun `Nikon khong net thi khong chup, lay net tay thi chup luon`() {
        val c = FakeNikonCamera(photo, jpeg).apply { focusWorks = false }
        val d = nikon(c).apply { begin() }
        assertFalse(d.shoot())
        assertEquals(0, c.shots)
        c.focusMode = 1
        assertTrue(d.shoot())
        assertEquals(1, c.shots)
    }

    @Test
    fun `Nikon doi cu dong khung hinh roi chup, sau do mo lai`() {
        val c = FakeNikonCamera(photo, jpeg).apply { old = true }
        val d = nikon(c).apply { begin() }
        assertTrue(d.shoot())
        assertEquals(1, c.shots)
        assertNotNull(d.liveFrame())
    }

    @Test
    fun `Nikon tu tat khung hinh thi app mo lai`() {
        val c = FakeNikonCamera(photo, jpeg).apply { liveDropsAfterShot = true }
        val d = nikon(c).apply { begin() }
        d.shoot()
        assertNull(d.liveFrame())
        assertNotNull(d.liveFrame())
    }

    @Test
    fun `Nikon khong mo duoc khung hinh thi noi ly do va thu lai sau ba giay`() {
        val c = FakeNikonCamera(photo, jpeg).apply { liveProhibit = 1 shl 17 }
        val d = nikon(c).apply { begin() }
        assertTrue("quá nóng" in d.look.problemVi!!)
        c.commands.clear()
        repeat(50) { assertNull(d.liveFrame()) }
        assertFalse(PtpCodes.NIKON_START_LIVE_VIEW in c.commands)
        c.liveProhibit = 0
        now += 3_000
        assertNotNull(d.liveFrame())
        assertNull(d.look.problemVi)
    }

    @Test
    fun `Nikon quay va dung, doi Z va doi cu`() {
        for (z in listOf(true, false)) {
            val c = FakeNikonCamera(photo, jpeg).apply { hasApplicationMode = z }
            val d = nikon(c).apply { begin() }
            assertTrue(d.record(true))
            assertTrue(c.recording)
            d.end()
            assertTrue(c.recording && c.liveOn, "app bị che thì không được làm dừng quay")
            d.begin()
            assertTrue(d.record(false))
            assertFalse(c.recording)
            assertEquals(0, c.applicationMode)
        }
    }

    @Test
    fun `Nikon khong quay duoc thi noi ly do va tra che do`() {
        val c = FakeNikonCamera(photo, jpeg).apply { movieProhibit = 1 shl 13 }
        val d = nikon(c).apply { begin() }
        assertFalse(d.record(true))
        assertTrue("công tắc Lv" in d.look.problemVi!!)
        assertEquals(0, c.applicationMode)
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

    @Test
    fun `ca hai hang chay trong vong lap, nhan anh va khong lam ngap log`() {
        val canon = FakeCanonCamera(photo, jpeg)
        val nikon = FakeNikonCamera(photo, jpeg)
        val cases = listOf(
            Triple(canon, PtpCodes.VENDOR_CANON) { canon.liveServed to canon.closed },
            Triple(nikon, PtpCodes.VENDOR_NIKON) { nikon.liveServed to nikon.closed },
        )
        for ((cam, vendor, seen) in cases) runTest {
            logs.clear()
            val clock = { testScheduler.currentTime }
            val c = CameraController(backgroundScope, { File("/tmp/${it.fileName}") }, { logs += it }, clock) { id ->
                DriverLookup.Supported { s, l ->
                    if (id == PtpCodes.VENDOR_CANON) CanonEosDriver(s, clock, l) { } else NikonDriver(s, clock, l) { }
                }
            }
            val got = mutableListOf<ReceivedImage>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { c.received.collect { got += it } }
            val w = Watcher()
            c.start(cam, vendor)
            advanceTimeBy(1_100)
            assertEquals(0, seen().first)
            c.startRemote(w)
            advanceTimeBy(2_000)
            assertNull(w.unsupported)
            assertTrue(w.frames in 30..50, "frames=${w.frames}")
            val quiet = logs.size
            advanceTimeBy(5_000)
            assertTrue(logs.size - quiet < 8, "log ngập: ${logs.drop(quiet).take(8)}")
            assertTrue(c.remote { it.shoot() })
            advanceTimeBy(3_500)
            assertEquals(1, got.size)
            assertContentEquals(photo, got[0].image.bytes)
            c.stopRemote(w)
            advanceTimeBy(1_000)
            val served = seen().first
            advanceTimeBy(2_000)
            assertEquals(served, seen().first)
            assertTrue(c.state.value is CameraState.Connected)
        }
    }
}
