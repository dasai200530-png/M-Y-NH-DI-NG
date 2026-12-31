package com.tetherlut.app.ui.session

import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import com.tetherlut.app.ai.NetKind
import com.tetherlut.app.ui.MainBottomBar
import com.tetherlut.app.ui.MainTab
import com.tetherlut.app.ui.status.CameraChip
import com.tetherlut.app.ui.status.Chip
import com.tetherlut.app.ui.status.StatusRow
import com.tetherlut.app.ui.status.Tone
import com.tetherlut.app.ui.theme.TetherTheme
import com.tetherlut.edit.session.Cull
import com.tetherlut.edit.session.NextMode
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

/**
 * Dựng màn Chụp thật (Compose) trên các cỡ màn hình, với ảnh vẽ giả: mọi nút chính phải nằm trong màn hình.
 * Cỡ ghi ở qualifiers là phần còn lại sau thanh trạng thái và thanh tab.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class ShootLayoutTest {
    private val compose = createComposeRule()

    /** Activity rỗng cho Compose; đăng ký ở đây để không phải thêm vào manifest của APK. */
    private val registerActivity = object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<Application>()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(registerActivity).around(compose)

    private val calls = mutableListOf<String>()
    private lateinit var root: View

    private val ui = ShootUi(
        sessionName = "Lan và Minh",
        order = (12 downTo 1).map { "p$it" },
        hero = "p12",
        saved = setOf("p9", "p8", "p7"),
        marks = mapOf("p10" to Cull.REJECT),
        luts = listOf(LutTile(null, "Gốc")) +
            listOf("Ấm áp", "Mát lạnh", "Film nhạt", "Tương phản", "Đen trắng", "Hoàng hôn phố cổ").map { LutTile(it, it) },
        currentLut = "Ấm áp",
        nextMode = NextMode.LIKE_PHOTO,
        likeLabel = "Như ảnh này",
        comboLabel = "Combo",
        combos = listOf("Phố chiều", "Đêm"),
        locked = false,
        save = ShootLogic.SaveLabel.SAVE,
        canSend = true,
    )

    private val actions = ShootActions(
        pick = { calls += "pick $it" },
        edit = { calls += "edit" },
        save = { calls += "save" },
        send = { calls += "send" },
        cull = { calls += "cull $it" },
        compare = { calls += "compare $it" },
        lut = { calls += "lut $it" },
        like = { calls += "like" },
        combo = { calls += "combo $it" },
        original = { calls += "original" },
        lock = { calls += "lock" },
        manage = { calls += "manage" },
    )

    private val slots = ShootSlots(
        hero = { m -> Box(m, contentAlignment = Alignment.Center) { FakePhoto(Color(0xFFFFB870), Modifier.fillMaxHeight().aspectRatio(2f / 3)) } },
        thumb = { _, m -> FakePhoto(Color(0xFFFFB870), m) },
        lut = { id, m -> FakePhoto(if (id == "Đen trắng") Color.Gray else Color(0xFFFF9E80), m) },
    )

    private fun show(ui: ShootUi = this.ui, sunlight: Boolean = false) {
        compose.setContent {
            root = androidx.compose.ui.platform.LocalView.current
            TetherTheme(sunlight) { ShootLayout(ui, actions, slots) }
        }
    }

    private fun mainButtonsFit(vararg buttons: String = arrayOf("LƯU", "Sửa", "Gửi")) {
        for (t in buttons.toList() + listOf("Ảnh sau", "Như ảnh này", "Ảnh 12/12")) compose.onNodeWithText(t).assertIsDisplayed()
        for (d in listOf("Giữ để xem ảnh gốc", "Thêm", "Bỏ", "Giữ")) {
            compose.onNodeWithContentDescription(d).assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        }
        compose.onNodeWithContentDescription("Khóa ảnh sau").assertIsDisplayed()
        // Nút dưới cùng không bị cắt.
        val screen = compose.onRoot().getBoundsInRoot()
        assertTrue(compose.onNodeWithText("LƯU", useUnmergedTree = false).getBoundsInRoot().bottom <= screen.bottom)
    }

    private fun shot(name: String) {
        val dir = System.getProperty("tetherlut.shotDir").orEmpty().ifEmpty { return }
        compose.waitForIdle()
        val view = root.rootView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(android.graphics.Canvas(bmp)) }
        File(dir).mkdirs()
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    @Config(qualifiers = "w412dp-h780dp-port-420dpi")
    fun `dien thoai doc`() {
        show()
        shot("dien-thoai")
        mainButtonsFit()
        // Ảnh là thứ to nhất trên màn hình.
        assertTrue(compose.onRoot().getBoundsInRoot().height * 0.5f < heroHeight())
    }

    @Test
    @Config(qualifiers = "w360dp-h540dp-port-320dpi")
    fun `dien thoai nho`() {
        show()
        shot("dien-thoai-nho")
        mainButtonsFit()
        val lock = compose.onNodeWithContentDescription("Khóa ảnh sau").getBoundsInRoot()
        for (t in listOf("Như ảnh này", "Combo")) assertTrue(t, compose.onNodeWithText(t).getBoundsInRoot().right <= lock.left)
    }

    @Test
    @Config(qualifiers = "w384dp-h720dp-port-420dpi")
    fun `che do ngoai nang chu to hon van vua`() {
        show(sunlight = true)
        shot("ngoai-nang")
        mainButtonsFit()
    }

    @Test
    @Config(qualifiers = "w412dp-h380dp-420dpi")
    fun `chia doi man hinh`() {
        show()
        for (t in listOf("LƯU", "Sửa", "Gửi")) compose.onNodeWithText(t).assertIsDisplayed()
        assertTrue(heroHeight() >= 120.dp)
        shot("chia-doi")
    }

    @Test
    @Config(qualifiers = "w1280dp-h670dp-land-240dpi")
    fun `may tinh bang ngang`() {
        show()
        shot("may-tinh-bang")
        mainButtonsFit()
        val save = compose.onNodeWithText("LƯU").getBoundsInRoot()
        val compare = compose.onNodeWithContentDescription("Giữ để xem ảnh gốc").getBoundsInRoot()
        assertTrue("bảng nút nằm bên phải ảnh", save.left > compare.right)
    }

    @Test
    @Config(qualifiers = "w840dp-h290dp-land-420dpi")
    fun `dien thoai ngang`() {
        show()
        shot("dien-thoai-ngang")
        for (t in listOf("LƯU", "Sửa", "Gửi", "Mát lạnh")) compose.onNodeWithText(t).assertIsDisplayed()
        compose.onNodeWithText("Như ảnh này").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w412dp-h780dp-port-420dpi")
    fun `bam nut goi dung viec`() {
        show()
        compose.onNodeWithText("LƯU").performClick()
        compose.onNodeWithText("Sửa").performClick()
        compose.onNodeWithText("Gửi").performClick()
        compose.onNodeWithContentDescription("Bỏ").performClick()
        compose.onNodeWithContentDescription("Giữ").performClick()
        compose.onNodeWithText("Mát lạnh").performClick()
        compose.onNodeWithContentDescription("Ảnh 11").performClick()
        compose.onNodeWithText("Như ảnh này").assertIsSelected().performClick()
        compose.onNodeWithContentDescription("Khóa ảnh sau").performClick()
        assertEquals(
            listOf("save", "edit", "send", "cull REJECT", "cull KEEP", "lut Mát lạnh", "pick p11", "like", "lock"), calls,
        )
        calls.clear()
        compose.onNodeWithText("Combo").performClick()
        compose.onNodeWithText("Phố chiều").performClick()
        compose.onNodeWithContentDescription("Thêm").performClick()
        compose.onNodeWithText("Cả buổi").performClick()
        assertEquals(listOf("combo Phố chiều", "manage"), calls)
    }

    @Test
    @Config(qualifiers = "w412dp-h780dp-port-420dpi")
    fun `giu nut so sanh thi hien goc, tha ra thi thoi`() {
        show()
        val button = compose.onNodeWithContentDescription("Giữ để xem ảnh gốc")
        button.performTouchInput { down(center) }
        compose.waitForIdle()
        assertEquals(listOf("compare true"), calls)
        button.performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(listOf("compare true", "compare false"), calls)
    }

    @Test
    @Config(qualifiers = "w412dp-h780dp-port-420dpi")
    fun `dang khoa thi khong doi duoc anh sau`() {
        show(ui.copy(locked = true, likeLabel = "Chỉnh đã khóa", save = ShootLogic.SaveLabel.SAVED, canSend = false, marks = mapOf("p12" to Cull.KEEP)))
        compose.onNodeWithText("Chỉnh đã khóa").assertIsNotEnabled()
        compose.onNodeWithText("Combo").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Mở khóa ảnh sau").assertIsEnabled()
        compose.onNodeWithText("Đã Lưu").assertIsNotEnabled()
        compose.onNodeWithText("Gửi").assertIsNotEnabled()
        shot("da-khoa")
    }

    /** Cả màn như trên máy: thanh trạng thái, màn Chụp, thanh tab. */
    private fun showWhole(cam: CameraChip, net: Chip, kind: NetKind, drive: Chip?) {
        compose.setContent {
            root = androidx.compose.ui.platform.LocalView.current
            TetherTheme(false) {
                Scaffold(
                    topBar = { StatusRow(cam, 3, net, kind, drive) {} },
                    bottomBar = { MainBottomBar(MainTab.CHUP) {} },
                ) { p -> ShootLayout(ui, actions, slots, Modifier.padding(p)) }
            }
        }
    }

    @Test
    @Config(qualifiers = "w384dp-h800dp-port-420dpi")
    fun `ca man hinh dien thoai`() {
        showWhole(CameraChip("Sony", Tone.OK, null, false), Chip("Wi-Fi", Tone.OK), NetKind.WIFI, Chip("Drive xong", Tone.OK))
        shot("ca-man-dien-thoai")
        mainButtonsFit("LƯU", "Sửa") // "Gửi" còn là tên một tab
        compose.onNodeWithText("Sony").assertIsDisplayed()
        compose.onNodeWithText("3 chưa lưu").assertIsDisplayed()
        compose.onNodeWithContentDescription("Drive xong").assertIsDisplayed()
        compose.onNodeWithText("Cài đặt").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-240dpi")
    fun `ca man hinh may tinh bang, mang yeu thi hien chu`() {
        showWhole(CameraChip("Đang nhận 25%", Tone.BUSY, null, false), Chip("Mạng yếu", Tone.WARN), NetKind.WIFI, Chip("Chờ tải · 4", Tone.WARN))
        shot("ca-man-may-tinh-bang")
        mainButtonsFit("LƯU", "Sửa") // "Gửi" còn là tên một tab
        compose.onNodeWithText("Mạng yếu").assertIsDisplayed()
        compose.onNodeWithText("Chờ tải · 4").assertIsDisplayed()
    }

    /** Từ mép trên màn hình tới đáy nút Bỏ (nằm ở góc dưới ảnh to). */
    private fun heroHeight() = compose.onNodeWithContentDescription("Bỏ").getBoundsInRoot().bottom
}

@Composable
private fun FakePhoto(sky: Color, modifier: Modifier) {
    Canvas(modifier) {
        drawRect(Brush.verticalGradient(listOf(sky, Color(0xFF6A4B50))))
        drawRect(Color(0xFF4A3640), Offset(0f, size.height * 0.4f), Size(size.width * 0.3f, size.height * 0.6f))
        drawCircle(Color(0xFFFFC9A0), size.width * 0.13f, Offset(size.width / 2, size.height * 0.35f))
        drawRect(Color(0xFFFFFBE0), Offset(size.width * 0.33f, size.height * 0.46f), Size(size.width * 0.34f, size.height * 0.45f))
    }
}

