package com.tetherlut.app.remote

import android.graphics.Bitmap
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.tetherlut.app.TetherApp
import com.tetherlut.app.ui.remote.ControlState
import com.tetherlut.app.ui.remote.RemoteCameraViewModel
import com.tetherlut.app.ui.remote.RemoteControlViewModel
import com.tetherlut.app.ui.remote.SaveState
import com.tetherlut.edit.remote.RemoteCode
import com.tetherlut.edit.remote.RemoteMsg
import com.tetherlut.edit.remote.ShotKind
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Máy quay và máy điều khiển thật (hai ViewModel) nối TCP với nhau trên máy này. Chỉ thiếu camera: khung hình và ảnh vừa
 * chụp được đưa vào đúng chỗ CameraX sẽ đưa.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = TetherApp::class)
class TwoPhonesTest {
    private val app = ApplicationProvider.getApplicationContext<TetherApp>()
    private var ip: String? = "127.0.0.1"
    private val camera = RemoteCameraViewModel(app) { ip }
    private val phone = RemoteControlViewModel(app)

    private fun until(what: String, check: () -> Boolean) {
        val end = System.nanoTime() + 15_000_000_000
        while (System.nanoTime() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            if (check()) return
            Thread.sleep(5)
        }
        throw AssertionError("chờ quá lâu: $what")
    }

    private fun picture(w: Int, h: Int, color: Int): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    private fun jpeg(): File = File(app.cacheDir, "chup.jpg").apply {
        outputStream().use { picture(400, 300, 0xFF3366CC.toInt()).compress(Bitmap.CompressFormat.JPEG, 95, it) }
    }

    private fun pairUp() {
        until("máy quay mở cổng") { camera.host.value.pair != null }
        phone.connect(camera.host.value.pair!!)
        until("ghép xong") { (phone.state.value as? ControlState.Paired)?.online == true && camera.host.value.peer != null }
        camera.onStatus { it.copy(ready = true, canFlip = true) }
        until("nhận trạng thái") { phone.status.value.ready }
    }

    private fun photosInSession() = runBlocking {
        val id = app.repository.activeSessionId()
        app.repository.observe(id).value!!.photos.values.toList()
    }

    @After
    fun stop() {
        phone.leave()
        ip = null
        val code = camera.host.value.pair?.code
        val logs = app.logFile.takeIf { it.exists() }?.readText().orEmpty()
        if (code != null) assertFalse("mã ghép không được vào log", code in logs || RemoteCode.pretty(code) in logs)
    }

    @Test
    fun `khung hinh toi may cam tay va hen gio hien tren ca hai may`() {
        pairUp()
        camera.onFrame(picture(96, 72, 0xFF22AA44.toInt()))
        until("khung hình") { phone.frame.value != null }
        assertEquals(96, phone.frame.value!!.width)
        phone.send(RemoteMsg.Shutter(10))
        until("đếm ngược") { phone.status.value.countdown == 10 && camera.status.value.countdown == 10 }
        phone.send(RemoteMsg.Stop)
        until("bỏ hẹn giờ") { phone.status.value.countdown == 0 && camera.status.value.countdown == 0 }
    }

    @Test
    fun `anh vua chup vao buoi cua may quay hien ngay o may cam tay va chep ve duoc`() {
        pairUp()
        val file = jpeg()
        val bytes = file.readBytes()
        camera.onPhoto(file)
        until("ảnh hiện ở máy cầm tay") { phone.shots.value.singleOrNull()?.preview != null }
        val shot = phone.shots.value.single()
        assertEquals(ShotKind.PHOTO, shot.info.kind)
        assertEquals(bytes.size.toLong(), shot.info.bytes)
        assertEquals("ảnh phải vào buổi đang mở của máy quay", 1, photosInSession().size)
        assertFalse("tệp tạm phải được dọn", file.exists())

        phone.fetch(shot.info.id)
        until("chép xong") { phone.saves.value[shot.info.id] is SaveState.Saved }
        // Hai "máy" dùng chung một app trong bài thử nên buổi có thêm một ảnh nữa, giống hệt ảnh gốc.
        val photos = photosInSession()
        assertEquals(2, photos.size)
        val dir = app.store.sessionDir(runBlocking { app.repository.activeSessionId() })
        for (p in photos) assertTrue(File(dir, p.file).readBytes().contentEquals(bytes))
    }

    @Test
    fun `rot mang roi tu noi lai va khong sot anh chup luc mat mang`() {
        pairUp()
        ip = null
        shadowOf(Looper.getMainLooper()).idle()
        until("máy cầm tay biết mất mạng") { (phone.state.value as? ControlState.Paired)?.online == false }
        assertFalse(phone.status.value.ready)
        camera.onPhoto(jpeg())
        until("ảnh vẫn được lưu") { camera.shots.value == 1 }
        ip = "127.0.0.1"
        until("nối lại") { (phone.state.value as? ControlState.Paired)?.online == true }
        until("thấy ảnh chụp lúc mất mạng") { phone.shots.value.singleOrNull()?.preview != null }
    }

    @Test
    fun `cong bi may khac chiem luc dau thi noi lai van dung cong cu`() {
        // Màn máy quay vừa thoát còn giữ cổng đầu trong chốc lát, nên màn mới mở cổng kế tiếp.
        var other: String? = "127.0.0.1"
        until("màn đầu mở cổng") { camera.host.value.pair != null }
        val second = RemoteCameraViewModel(app) { other }
        until("màn sau mở cổng") { second.host.value.pair != null }
        val port = second.host.value.pair!!.port
        assertTrue(port != camera.host.value.pair!!.port)
        ip = null
        other = null
        until("cả hai mất mạng") { second.host.value.pair == null && camera.host.value.pair == null }
        other = "127.0.0.1"
        until("có mạng lại") { second.host.value.pair != null }
        assertEquals(port, second.host.value.pair!!.port)
        other = null
    }

    @Test
    fun `sai ma thi quay ve man ghep voi loi ro rang`() {
        until("máy quay mở cổng") { camera.host.value.pair != null }
        val pair = camera.host.value.pair!!
        phone.connect(pair.copy(code = RemoteCode.create()))
        until("báo sai mã") { (phone.state.value as? ControlState.Pairing)?.problem != null }
        assertTrue((phone.state.value as ControlState.Pairing).problem!!.startsWith("Sai mã"))
        assertEquals(null, camera.host.value.peer)
        phone.connect(pair)
        until("đúng mã thì vào được") { phone.state.value is ControlState.Paired }
        assertNotNull(camera.host.value.pair)
    }
}
