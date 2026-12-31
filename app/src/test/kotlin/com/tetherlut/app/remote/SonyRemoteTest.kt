package com.tetherlut.app.remote

import android.graphics.Bitmap
import android.os.Looper
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.tetherlut.app.TetherApp
import com.tetherlut.app.ui.remote.ControlState
import com.tetherlut.app.ui.remote.RemoteCameraViewModel
import com.tetherlut.app.ui.remote.RemoteControlViewModel
import com.tetherlut.app.ui.remote.SaveState
import com.tetherlut.edit.remote.RemoteMsg
import com.tetherlut.edit.remote.ShotKind
import com.tetherlut.ptp.FakeCanonCamera
import com.tetherlut.ptp.FakeNikonCamera
import com.tetherlut.ptp.FakeSonyCamera
import com.tetherlut.ptp.MovieButton
import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Cả đường đi: máy cầm tay → TCP → điện thoại cắm cáp → lệnh PTP → máy Sony giả, và ngược lại. Chỉ thiếu dây USB và máy
 * ảnh thật.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = TetherApp::class)
class SonyRemoteTest {
    private val app = ApplicationProvider.getApplicationContext<TetherApp>()
    private var ip: String? = "127.0.0.1"
    private val rig = RemoteCameraViewModel(app, tethered = true) { ip }
    private val phone = RemoteControlViewModel(app)
    private val photo = jpeg(600, 400, 0xFF3366CC.toInt())
    private val sony = FakeSonyCamera(photo, jpeg(1024, 680, 0xFF22AA44.toInt()))

    private fun jpeg(w: Int, h: Int, color: Int): ByteArray = ByteArrayOutputStream().also {
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }.compress(Bitmap.CompressFormat.JPEG, 90, it)
    }.toByteArray()

    private fun until(what: String, seconds: Int = 15, check: () -> Boolean) {
        val end = System.nanoTime() + seconds * 1_000_000_000L
        while (System.nanoTime() < end) {
            // Đồng hồ của main thread giả chỉ chạy khi được đẩy: giờ chờ (delay) phải trôi như thật.
            shadowOf(Looper.getMainLooper()).idleFor(5, TimeUnit.MILLISECONDS)
            if (check()) return
            Thread.sleep(5)
        }
        throw AssertionError("chờ quá lâu: $what; máy cầm tay: ${phone.status.value}; nút: ${sony.buttons}")
    }

    private fun pairUp() {
        rig.start()
        until("mở cổng") { rig.host.value.pair != null }
        phone.connect(rig.host.value.pair!!)
        until("ghép xong") { (phone.state.value as? ControlState.Paired)?.online == true }
    }

    private fun plugIn() {
        app.camera.controller.start(sony, 0x054C)
        until("máy ảnh sẵn sàng") { phone.status.value.ready }
    }

    private fun photosInSession() = runBlocking {
        app.repository.observe(app.repository.activeSessionId()).value!!.photos.values.toList()
    }

    @After
    fun stop() {
        phone.leave()
        app.camera.controller.stop()
        ip = null
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `chua cam cap thi may cam tay thay cau huong dan, cam vao thi co khung hinh`() {
        pairUp()
        until("câu hướng dẫn") { phone.status.value.note?.contains("cáp") == true }
        assertTrue(phone.status.value.external)
        assertFalse(phone.status.value.ready)
        plugIn()
        until("khung hình") { phone.frame.value != null && rig.frame.value != null }
        assertEquals(1024, phone.frame.value!!.width)
        until("hết câu hướng dẫn") { phone.status.value.note == null }
        assertEquals(64, phone.status.value.cameraBattery)
    }

    @Test
    fun `chup tu may cam tay thi anh vao buoi mot lan va chep ve duoc`() {
        pairUp()
        plugIn()
        phone.send(RemoteMsg.Shutter())
        until("ảnh hiện ở máy cầm tay") { phone.shots.value.singleOrNull()?.preview != null }
        until("nút chụp sẵn sàng lại") { !phone.status.value.busy }
        assertEquals(listOf("D2C1=2", "D2C2=2", "D2C2=1", "D2C1=1"), sony.buttons)
        assertEquals(1, photosInSession().size)
        val info = phone.shots.value.single().info
        assertEquals(photo.size.toLong(), info.bytes)
        assertFalse(info.onCard)
        phone.fetch(info.id)
        until("chép xong") { phone.saves.value[info.id] is SaveState.Saved }
        // Bấm nút trên thân máy ảnh: ảnh cũng phải hiện ở máy cầm tay.
        sony.pressOnBody()
        until("ảnh thứ hai") { phone.shots.value.size == 2 }
    }

    @Test
    fun `quay va dung tu may cam tay, clip nam trong the`() {
        sony.movieButton = MovieButton.TOGGLE
        pairUp()
        plugIn()
        phone.send(RemoteMsg.SetMode(ShotKind.VIDEO))
        until("chế độ video") { phone.status.value.mode == ShotKind.VIDEO }
        phone.send(RemoteMsg.Shutter())
        until("đang quay") { phone.status.value.recording && sony.recording }
        val served = sony.liveServed
        until("vẫn có khung hình khi quay") { sony.liveServed > served + 5 }
        phone.send(RemoteMsg.Stop)
        until("đã dừng") { !phone.status.value.recording && !sony.recording }
        until("clip hiện ở máy cầm tay") { phone.shots.value.singleOrNull()?.preview != null }
        val clip = phone.shots.value.single().info
        assertEquals(ShotKind.VIDEO, clip.kind)
        assertTrue(clip.onCard)
    }

    @Test
    fun `quay bang nut tren than may anh van thay dang quay`() {
        pairUp()
        plugIn()
        sony.pressMovieOnBody()
        until("đang quay") { phone.status.value.recording }
        sony.pressMovieOnBody()
        until("đã dừng") { !phone.status.value.recording && phone.shots.value.size == 1 }
    }

    @Test
    fun `khong lay duoc net thi bao va bam lai duoc`() {
        sony.focusResult = 3
        pairUp()
        plugIn()
        phone.send(RemoteMsg.Shutter())
        until("đang chụp") { phone.status.value.busy }
        until("hết chờ", 8) { !phone.status.value.busy }
        assertTrue(sony.held.isEmpty())
        sony.focusResult = 2
        phone.send(RemoteMsg.Shutter())
        until("ảnh") { phone.shots.value.size == 1 && !phone.status.value.busy }
    }

    @Test
    fun `banh xe o Movie thi khong bam chup bua`() {
        sony.program = 0x8053
        pairUp()
        plugIn()
        phone.send(RemoteMsg.Shutter())
        phone.send(RemoteMsg.SetMode(ShotKind.VIDEO))
        until("lệnh sau vẫn chạy") { phone.status.value.mode == ShotKind.VIDEO && !phone.status.value.busy }
        assertTrue(sony.buttons.isEmpty())
    }

    @Test
    fun `anh chi ghi vao the thi khong bat cho`() {
        sony.saveDestination = 0x10
        pairUp()
        plugIn()
        phone.send(RemoteMsg.Shutter())
        until("đã bấm") { sony.buttons.size == 4 }
        until("không kẹt chờ ảnh", 3) { !phone.status.value.busy }
        assertTrue(phone.shots.value.isEmpty())
    }

    @Test
    fun `rut cap giua luc quay roi cam lai`() {
        pairUp()
        plugIn()
        phone.send(RemoteMsg.SetMode(ShotKind.VIDEO))
        phone.send(RemoteMsg.Shutter())
        until("đang quay") { phone.status.value.recording }
        sony.close()
        until("báo mất máy ảnh") { !phone.status.value.ready && !phone.status.value.recording && phone.status.value.note != null }
        app.camera.controller.start(FakeSonyCamera(photo, photo), 0x054C)
        until("nối lại") { phone.status.value.ready && phone.status.value.note == null }
    }

    @Test
    fun `roi man khi dang quay thi may anh dung quay va tra lai nut tren than may`() {
        sony.priority = 0
        pairUp()
        plugIn()
        assertEquals(1, sony.priority)
        phone.send(RemoteMsg.SetMode(ShotKind.VIDEO))
        phone.send(RemoteMsg.Shutter())
        until("đang quay") { phone.status.value.recording }
        ViewModelStore().apply { put("vm", rig) }.clear()
        until("máy ảnh dừng") { !sony.recording }
        until("trả quyền") { sony.priority == 0 }
        val served = sony.liveServed
        Thread.sleep(300)
        assertEquals("rời màn thì thôi lấy khung hình", served, sony.liveServed)
        assertNull(app.camera.lastError.value)
    }

    @Test
    fun `Canon va Nikon cung xem, chup va quay duoc tu may cam tay`() {
        val canon = FakeCanonCamera(photo, jpeg(960, 640, 0xFF22AA44.toInt()))
        val nikon = FakeNikonCamera(photo, jpeg(640, 424, 0xFF22AA44.toInt()))
        pairUp()
        for ((cam, vendor, width) in listOf(Triple(canon, 0x04A9, 960), Triple(nikon, 0x04B0, 640))) {
            val before = phone.shots.value.size
            app.camera.controller.start(cam, vendor)
            until("khung hình $width") { phone.status.value.ready && phone.frame.value?.width == width }
            phone.send(RemoteMsg.SetMode(ShotKind.PHOTO))
            until("chế độ ảnh $width") { phone.status.value.mode == ShotKind.PHOTO }
            until("hết câu hướng dẫn") { phone.status.value.note == null }
            phone.send(RemoteMsg.Shutter())
            until("ảnh $width") { phone.shots.value.size == before + 1 && !phone.status.value.busy }
            phone.send(RemoteMsg.SetMode(ShotKind.VIDEO))
            phone.send(RemoteMsg.Shutter())
            until("đang quay $width") { phone.status.value.recording && (canon.recording || nikon.recording) }
            phone.send(RemoteMsg.Stop)
            until("đã dừng $width") { !phone.status.value.recording && !canon.recording && !nikon.recording }
            until("clip $width") { phone.shots.value.size == before + 2 }
        }
        assertEquals(2, photosInSession().size)
    }

    @Test
    fun `Canon tu choi quay thi may cam tay thay ly do`() {
        val canon = FakeCanonCamera(photo, jpeg(960, 640, 0)).apply { refusesMovie = true }
        pairUp()
        app.camera.controller.start(canon, 0x04A9)
        until("sẵn sàng") { phone.status.value.ready }
        phone.send(RemoteMsg.SetMode(ShotKind.VIDEO))
        phone.send(RemoteMsg.Shutter())
        val said = CopyOnWriteArrayList<String>()
        val listening = CoroutineScope(Dispatchers.Default).launch { app.messages.collect { said += it } }
        until("lý do") { said.any { "bánh xe" in it } }
        listening.cancel()
        assertFalse(phone.status.value.recording)
    }
}
