package com.tetherlut.app.ui.remote

import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.tetherlut.app.ui.theme.TetherTheme
import com.tetherlut.edit.remote.CamStatus
import com.tetherlut.edit.remote.RemoteMsg
import com.tetherlut.edit.remote.RemotePair
import com.tetherlut.edit.remote.ShotKind
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Dựng thật các màn của Hai điện thoại với khung hình vẽ giả: nút chính phải bấm được và gửi đúng lệnh. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class RemoteLayoutTest {
    private val compose = createComposeRule()
    private val registerActivity = object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<Application>()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(registerActivity).around(compose)

    private val sent = mutableListOf<RemoteMsg>()
    private val calls = mutableListOf<String>()
    private lateinit var root: View

    private val ready = CamStatus(
        ready = true, canFlip = true, minZoom = .6f, maxZoom = 10f, hasTorch = true, battery = 74, freeBytes = 60_000_000_000,
    )
    private val ui = ControlUi("S24 Ultra", true, ready, 3, true, "a", 12)

    /** Cảnh giả: trời, biển, một người đứng giữa. */
    private fun scene(w: Int, h: Int): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, h * .55f, 0xFF6FB1E8.toInt(), 0xFFFFE0B8.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h * .55f, p)
        p.shader = null
        p.color = 0xFF2E7D9A.toInt()
        c.drawRect(0f, h * .55f, w.toFloat(), h * .75f, p)
        p.color = 0xFFD9C08A.toInt()
        c.drawRect(0f, h * .75f, w.toFloat(), h.toFloat(), p)
        p.color = 0xFFB03A48.toInt()
        c.drawRoundRect(w * .45f, h * .48f, w * .55f, h * .82f, 20f, 20f, p)
        p.color = 0xFFE8B998.toInt()
        c.drawCircle(w * .5f, h * .43f, h * .04f, p)
    }

    private fun show(content: @Composable () -> Unit) = compose.setContent {
        root = LocalView.current
        TetherTheme(false, content)
    }

    private fun shot(name: String) {
        val dir = System.getProperty("tetherlut.shotDir").orEmpty().ifEmpty { return }
        compose.waitForIdle()
        val view = root.rootView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bmp)) }
        File(dir).mkdirs()
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private var turns = 0
    private val sony = CamStatus(ready = true, external = true, battery = 74, cameraBattery = 64)

    private fun control(ui: ControlUi, frame: Bitmap = scene(720, 960)) = show {
        ControlLayout(
            ui,
            ControlActions({ calls += "back" }, { sent += it }, { calls += "timer $it" }, { calls += "grid" }, { calls += "open" }, { calls += "turn" }),
            live = { m -> LiveView(frame, ui.grid, m, turns, ui.status.external) { x, y -> sent += RemoteMsg.Focus(x, y) } },
            thumb = { m -> Box(m.background(Color(0xFF6FB1E8))) },
        )
    }

    private fun bigEnough(vararg labels: String) {
        val screen = compose.onRoot().getBoundsInRoot()
        for (l in labels) {
            val n = compose.onNodeWithContentDescription(l).assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
            val b = n.getBoundsInRoot()
            assertTrue(l, b.left >= screen.left && b.right <= screen.right && b.top >= screen.top && b.bottom <= screen.bottom)
        }
    }

    private val controls = arrayOf(
        "Quay lại", "Đèn máy quay", "Lưới", "Hẹn giờ 3 giây", "Xem ảnh vừa chụp", "Chụp", "Đổi camera trước sau",
    )

    @Test
    @Config(qualifiers = "w384dp-h780dp-port-420dpi")
    fun `may dieu khien doc`() {
        control(ui)
        shot("dk-doc")
        bigEnough(*controls)
        compose.onNodeWithContentDescription("Chụp").performClick()
        compose.onNodeWithText("Video").performClick()
        compose.onNodeWithText("2×").performClick()
        compose.onNodeWithContentDescription("Đổi camera trước sau").performClick()
        compose.onNodeWithContentDescription("Đèn máy quay").performClick()
        assertEquals(
            listOf(RemoteMsg.Shutter(3), RemoteMsg.SetMode(ShotKind.VIDEO), RemoteMsg.Zoom(2f), RemoteMsg.Flip, RemoteMsg.Torch(true)),
            sent,
        )
        compose.onNodeWithContentDescription("Hẹn giờ 3 giây").performClick()
        compose.onNodeWithContentDescription("Xem ảnh vừa chụp").performClick()
        assertEquals(listOf("timer 10", "open"), calls)
        compose.onNodeWithText("1×").assertIsSelected()
    }

    @Test
    @Config(qualifiers = "w384dp-h780dp-port-420dpi")
    fun `cham vao khung hinh thi lay net dung diem`() {
        control(ui)
        val live = compose.onNodeWithContentDescription("Khung hình trực tiếp")
        val b = live.getBoundsInRoot()
        // Khung 3:4 không bị kéo méo.
        assertEquals(.75f, (b.right - b.left) / (b.bottom - b.top), .01f)
        live.performTouchInput { down(androidx.compose.ui.geometry.Offset(width * .25f, height * .4f)); up() }
        val f = sent.single() as RemoteMsg.Focus
        assertEquals(.25f, f.x, .01f)
        assertEquals(.4f, f.y, .01f)
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land-420dpi")
    fun `may dieu khien ngang dang quay`() {
        control(ui.copy(status = ready.copy(mode = ShotKind.VIDEO, recording = true, recordedMs = 65_000)), scene(1280, 720))
        shot("dk-ngang-quay")
        bigEnough("Dừng quay", "Hẹn giờ 3 giây", "Xem ảnh vừa chụp")
        compose.onNodeWithText("1:05").assertIsDisplayed()
        compose.onNodeWithContentDescription("Đổi camera trước sau").assertIsNotEnabled()
        compose.onNodeWithText("Ảnh").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Dừng quay").performClick()
        assertEquals(listOf<RemoteMsg>(RemoteMsg.Stop), sent)
    }

    @Test
    @Config(qualifiers = "w320dp-h560dp-port-320dpi")
    fun `man hinh nho dang dem nguoc`() {
        control(ui.copy(status = ready.copy(countdown = 2, battery = 9)))
        shot("dk-nho-dem")
        bigEnough("Quay lại", "Đèn máy quay", "Lưới", "Hẹn giờ 3 giây", "Bỏ hẹn giờ")
        compose.onNodeWithText("2").assertIsDisplayed()
        compose.onNodeWithText("Pin máy quay còn 9%").assertIsDisplayed()
        compose.onNodeWithContentDescription("Bỏ hẹn giờ").performClick()
        assertEquals(listOf<RemoteMsg>(RemoteMsg.Stop), sent)
    }

    @Test
    @Config(qualifiers = "w384dp-h780dp-port-420dpi")
    fun `mat ket noi thi khong bam chup duoc`() {
        control(ui.copy(online = false, status = ready.copy(ready = false)))
        shot("dk-mat-mang")
        compose.onNodeWithText("Mất kết nối, đang nối lại…").assertIsDisplayed()
        compose.onNodeWithContentDescription("Chụp").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Xem ảnh vừa chụp").assertIsEnabled() // ảnh đã nhận vẫn xem được
    }

    private fun camera(ui: CameraPhoneUi, frame: Bitmap) = show {
        CameraPhoneLayout(ui, CameraPhoneActions({ calls += "back" }, { sent += it }, { calls += "dim" }, { calls += "code" }, { calls += "turn" })) { m ->
            LiveView(frame, false, m, turns, ui.status.external)
        }
    }

    @Test
    @Config(qualifiers = "w384dp-h780dp-port-420dpi")
    fun `dieu khien may anh Sony`() {
        control(ui.copy(status = sony.copy(cameraBattery = 12)), scene(1024, 680))
        shot("sony-dk-doc")
        bigEnough("Quay lại", "Lưới", "Hẹn giờ 3 giây", "Chụp", "Xoay khung hình", "Xem ảnh vừa chụp")
        compose.onNodeWithText("S24 Ultra · 74% · Máy ảnh 12%").assertIsDisplayed()
        compose.onNodeWithText("Pin máy ảnh còn 12%").assertIsDisplayed()
        compose.onNodeWithContentDescription("Đèn máy quay").assertDoesNotExist()
        compose.onNodeWithContentDescription("Đổi camera trước sau").assertDoesNotExist()
        compose.onNodeWithText("1×").assertDoesNotExist()
        compose.onNodeWithContentDescription("Xoay khung hình").performClick()
        assertEquals(listOf("turn"), calls)
    }

    @Test
    @Config(qualifiers = "w384dp-h780dp-port-420dpi")
    fun `may anh dung doc thi xoay khung hinh cho dung chieu`() {
        turns = 1
        control(ui.copy(status = sony), scene(1024, 680))
        val b = compose.onNodeWithContentDescription("Khung hình trực tiếp").getBoundsInRoot()
        assertEquals("cao hơn rộng, không méo", 680f / 1024, (b.right - b.left) / (b.bottom - b.top), .01f)
        val screen = compose.onRoot().getBoundsInRoot()
        assertTrue(b.left >= screen.left && b.right <= screen.right)
        compose.onNodeWithContentDescription("Khung hình trực tiếp").performTouchInput { down(center); up() }
        compose.onNodeWithText("Máy ảnh lấy nét").assertIsDisplayed()
        shot("sony-dk-xoay")
    }

    @Test
    @Config(qualifiers = "w384dp-h780dp-port-420dpi")
    fun `chua cam cap may anh`() {
        control(ui.copy(status = sony.copy(ready = false, note = "Chưa thấy máy ảnh. Bật máy ảnh và cắm cáp OTG nối nó với điện thoại đi kèm.")), scene(1024, 680))
        shot("sony-chua-cap")
        compose.onNodeWithText("Chưa thấy máy ảnh. Bật máy ảnh và cắm cáp OTG nối nó với điện thoại đi kèm.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Chụp").assertIsNotEnabled()
    }

    @Test
    @Config(qualifiers = "w384dp-h780dp-port-420dpi")
    fun `may cam cap cho ghep va bao thieu cap`() {
        camera(CameraPhoneUi(sony.copy(ready = false, note = "Chưa thấy máy ảnh. Bật máy ảnh và cắm cáp OTG nối nó với điện thoại đi kèm."), null, pair, 0, true), scene(1024, 680))
        shot("sony-mq")
        val note = compose.onNodeWithText("Chưa thấy máy ảnh. Bật máy ảnh và cắm cáp OTG nối nó với điện thoại đi kèm.").assertIsDisplayed().getBoundsInRoot()
        val code = compose.onNodeWithText("ABCD-2345").assertIsDisplayed().getBoundsInRoot()
        assertTrue("câu hướng dẫn không đè lên mã", code.bottom <= note.top)
        bigEnough("Xoay khung hình")
    }

    @Test
    @Config(qualifiers = "w384dp-h780dp-port-420dpi")
    fun `clip trong the may anh khong co nut luu`() {
        val shots = listOf(ShotUi("c", ShotKind.VIDEO, 0, 21_000, null, onCard = true))
        show { ShotLayout(shots, "c", {}, {}, { calls += "save" }, { _, _ -> }) { m -> LiveView(scene(1024, 680), false, m) } }
        shot("sony-clip")
        compose.onNodeWithText("Clip nằm trong thẻ máy ảnh").assertIsDisplayed()
        compose.onNodeWithText("Lưu về máy này", substring = true).assertDoesNotExist()
    }

    private val pair = RemotePair("192.168.43.1", 8790, "ABCD2345")

    @Test
    @Config(qualifiers = "w384dp-h780dp-port-420dpi")
    fun `may quay cho ghep`() {
        camera(CameraPhoneUi(ready, null, pair, 0, true), scene(720, 960))
        shot("mq-ma")
        compose.onNodeWithContentDescription("Mã QR ghép máy").assertIsDisplayed().assertWidthIsAtLeast(180.dp)
        compose.onNodeWithText("ABCD-2345").assertIsDisplayed()
        compose.onNodeWithText("Hoặc gõ: 192.168.43.1:8790").assertIsDisplayed()
        bigEnough("Chụp", "Ẩn mã", "Tối màn hình", "Đổi camera trước sau")
    }

    @Test
    @Config(qualifiers = "w384dp-h780dp-port-420dpi")
    fun `may quay chua co mang thi chi cach`() {
        camera(CameraPhoneUi(ready, null, null, 0, true), scene(720, 960))
        shot("mq-chua-mang")
        compose.onNodeWithText("Chưa có Wi-Fi").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land-420dpi")
    fun `may quay nam ngang`() {
        camera(CameraPhoneUi(ready.copy(mode = ShotKind.VIDEO, countdown = 3), "Reno 5G", pair, 4, false), scene(1280, 720))
        shot("mq-ngang")
        bigEnough("Bỏ hẹn giờ", "Tối màn hình", "Mã ghép")
        compose.onNodeWithText("3").assertIsDisplayed()
        compose.onNodeWithText("Đã lưu 4").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land-420dpi")
    fun `may quay nam ngang van hien du ma`() {
        camera(CameraPhoneUi(ready, null, pair, 0, true), scene(960, 720))
        shot("mq-ngang-ma")
        compose.onNodeWithContentDescription("Mã QR ghép máy").assertIsDisplayed()
        val code = compose.onNodeWithText("ABCD-2345").assertIsDisplayed().getBoundsInRoot()
        assertTrue(code.bottom <= compose.onRoot().getBoundsInRoot().bottom)
    }

    @Test
    @Config(qualifiers = "w384dp-h780dp-port-420dpi")
    fun `chon vai`() {
        show { RemoteHomeScreen({ calls += "back" }, { calls += "camera" }, { calls += "sony" }, { calls += "control" }) }
        shot("chon-vai")
        compose.onNodeWithText("Máy quay").performClick()
        compose.onNodeWithText("Máy ảnh Sony").performClick()
        compose.onNodeWithText("Máy điều khiển").performClick()
        assertEquals(listOf("camera", "sony", "control"), calls)
    }

    @Test
    @Config(qualifiers = "w384dp-h780dp-port-420dpi")
    fun `go ma bang tay`() {
        val got = mutableListOf<RemotePair>()
        show { PairLayout("Không thấy máy quay.", true, {}, {}, { got += it }) { } }
        compose.onNodeWithText("Nối").assertIsNotEnabled()
        compose.onNodeWithText("Địa chỉ trên máy quay").performTextInput("192.168.43.1:8790")
        compose.onNodeWithText("Mã 8 ký tự").performTextInput("abcd-2345")
        shot("go-ma")
        compose.onNodeWithText("Nối").assertIsEnabled().performClick()
        assertEquals(listOf(pair), got)
    }

    @Test
    @Config(qualifiers = "w384dp-h780dp-port-420dpi")
    fun `quet ma`() {
        val frame = scene(720, 960)
        show { PairLayout(null, false, { calls += "typing $it" }, {}, {}) { m -> LiveView(frame, false, m) } }
        shot("quet")
        compose.onNodeWithText("Gõ mã").performClick()
        assertEquals(listOf("typing true"), calls)
    }

    @Test
    @Config(qualifiers = "w384dp-h780dp-port-420dpi")
    fun `xem anh vua chup`() {
        val shots = listOf(
            ShotUi("c", ShotKind.PHOTO, 5_400_000, 0, null),
            ShotUi("b", ShotKind.VIDEO, 84_000_000, 21_000, SaveState.Loading(.42f)),
            ShotUi("a", ShotKind.VIDEO, 84_000_000, 21_000, SaveState.Saved(Uri.parse("content://x"))),
        )
        val frame = scene(720, 960)
        val open = androidx.compose.runtime.mutableStateOf("c")
        show {
            ShotLayout(
                shots, open.value, { open.value = it }, {}, { calls += "save" },
                thumb = { _, m -> Box(m.background(Color(0xFF6FB1E8))) },
            ) { m -> LiveView(frame, false, m) }
        }
        shot("xem-anh")
        compose.onNodeWithText("Ảnh 3/3").assertIsDisplayed()
        compose.onNodeWithText("Lưu về máy này (5 MB)").performClick()
        assertEquals(listOf("save"), calls)
        compose.runOnUiThread { open.value = "b" }
        compose.onNodeWithText("Clip 2/3 · 0:21").assertIsDisplayed()
        compose.onNodeWithText("Đang chép 42% của 84 MB").assertIsDisplayed()
        shot("xem-clip")
        compose.runOnUiThread { open.value = "a" }
        compose.onNodeWithText("Xem clip").assertIsDisplayed()
    }
}
