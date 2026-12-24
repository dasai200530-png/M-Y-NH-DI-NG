package com.tetherlut.app.ui.video

import android.content.ComponentName
import android.graphics.Bitmap
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.tetherlut.app.TetherApp
import com.tetherlut.app.ui.settings.SetupSteps
import com.tetherlut.app.ui.settings.driveSteps
import com.tetherlut.app.ui.settings.geminiSteps
import com.tetherlut.app.ui.theme.TetherTheme
import com.tetherlut.app.video.fakePortrait
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.PhotoSource
import com.tetherlut.edit.session.SavedInfo
import com.tetherlut.edit.video.template.BuiltInTemplates
import com.tetherlut.edit.video.template.FrameStyle
import com.tetherlut.edit.video.template.TextFont
import java.io.File
import kotlinx.coroutines.runBlocking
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

/** Màn Video thật với buổi chụp thật (ảnh vẽ giả): chọn mẫu, đổi chữ, đổi nhạc phải tới đúng chỗ. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = TetherApp::class, qualifiers = "w412dp-h850dp-port-420dpi")
class VideoScreenTest {
    private val compose = createComposeRule()

    private val registerActivity = object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<TetherApp>()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(registerActivity).around(compose)

    private val app: TetherApp get() = ApplicationProvider.getApplicationContext()
    private lateinit var root: View

    private fun open(count: Int = 6): VideoViewModel {
        val id = runBlocking {
            val s = app.repository.create("Thử")
            app.store.originalsDir(s.id).mkdirs()
            val photos = List(count) { i ->
                val b = fakePortrait(300, 450, i)
                File(app.store.originalsDir(s.id), "$i.jpg").outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                Photo("$i", "originals/$i.jpg", "$i.jpg", PhotoSource.LIBRARY, 1L + i, 1L + i, saved = SavedInfo("content://x/$i", "k", 1))
            }
            app.repository.addPhotos(s.id, photos)
            s.id
        }
        val vm = VideoViewModel(app, SavedStateHandle(mapOf("sessionId" to id)))
        compose.setContent {
            root = LocalView.current
            TetherTheme(false) { VideoScreen(app, onBack = {}, onOpenQr = { _, _ -> }, vm = vm) }
        }
        compose.waitUntilAtLeastOneExists(hasText("Tự động"), 10_000)
        compose.runOnUiThread { repeat(count) { if ("p:$it" !in vm.selection.value) vm.toggle("p:$it") } }
        compose.waitForIdle()
        return vm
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

    /** Danh sách ngoài cùng của màn hình (hàng mẫu cũng cuộn được, nhưng theo chiều ngang). */
    private val page get() = compose.onAllNodes(hasScrollToNodeAction()).onFirst()

    private fun pickTemplate(name: String): SemanticsNodeInteraction {
        compose.onAllNodes(hasScrollToNodeAction())[1].performScrollToNode(hasText(name))
        return compose.onNode(hasText(name) and hasClickAction()).performClick()
    }

    @Test
    fun `chon mau, doi chu, doi nhac`() {
        val vm = open()
        Thread.sleep(1500)
        shot("video-tu-dong")
        pickTemplate("Tết sum vầy").assertIsSelected()
        assertEquals("builtin-tet", vm.templateId.value)
        Thread.sleep(1500)
        shot("video-mau-tet")
        page.performScrollToNode(hasContentDescription("Đổi ảnh đúng nhịp"))
        shot("video-nhac")
        compose.onNode(hasSetTextAction() and hasText("Chúc mừng năm mới")).performTextReplacement("Nhà Lan 2027")
        compose.waitForIdle()
        assertEquals(mapOf(0 to "Nhà Lan 2027"), vm.texts.value["builtin-tet"])
        compose.onNode(hasText("Tết về") and hasClickAction()).performScrollTo().assertIsSelected()
        compose.onNode(hasText("Phố đêm") and hasClickAction()).performScrollTo().performClick().assertIsSelected()
        assertEquals(MusicPick.Track("pho-dem"), vm.pick.value)
        // Chọn lại đúng bài của mẫu thì quay về "theo mẫu".
        compose.onNode(hasText("Tết về") and hasClickAction()).performScrollTo().performClick()
        assertEquals(MusicPick.FromTemplate, vm.pick.value)
        compose.onNode(hasText("Không nhạc") and hasClickAction()).performScrollTo().performClick().assertIsSelected()
        compose.onNode(hasText("Nghe thử")).assertDoesNotExist()
    }

    @Test
    fun `nut tao va xem truoc luon trong man hinh`() {
        open(30)
        pickTemplate("Cưới viền vàng")
        compose.onNode(hasText("Xem trước") and hasClickAction()).assertIsDisplayed().assertIsEnabled().performClick()
        compose.waitUntilAtLeastOneExists(hasText("Đóng"), 5_000)
        compose.onNode(hasText("Đóng")).performClick()
        compose.waitForIdle()
        assertTrue(compose.onAllNodes(hasText("Đóng")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `sua mau, doi khung chu nhac roi luu`() {
        val copy = runBlocking { app.videoTemplates.duplicate(checkNotNull(app.videoTemplates.get("builtin-noel"))) }
        val vm = TemplateEditorViewModel(app, SavedStateHandle(mapOf("templateId" to copy.id)))
        compose.setContent {
            root = LocalView.current
            TetherTheme(false) { TemplateEditorScreen(onBack = {}, vm = vm) }
        }
        compose.waitUntilAtLeastOneExists(hasText("Khung có sẵn"), 5_000)
        Thread.sleep(800)
        shot("sua-mau")
        compose.onNode(hasText("Cuộn phim") and hasClickAction()).performScrollTo().performClick()
        compose.onNode(hasText("Máy chữ") and hasClickAction()).performScrollTo().performClick()
        compose.onNode(hasText("Phố đêm") and hasClickAction()).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNode(hasText("Lưu") and hasClickAction()).performClick()
        compose.waitUntil(5_000) { compose.waitForIdle(); !vm.dirty.value }
        val saved = runBlocking { checkNotNull(app.videoTemplates.get(copy.id)) }
        assertEquals(FrameStyle.FILM, saved.frameStyle)
        assertEquals(TextFont.MONO, saved.font)
        assertEquals("pho-dem", saved.track)
    }

    @Test
    fun `quan ly mau hien du mau co hinh`() {
        val vm = VideoTemplatesViewModel(app)
        compose.setContent {
            root = LocalView.current
            TetherTheme(false) { VideoTemplatesScreen(app, onBack = {}, onEdit = {}, vm = vm) }
        }
        compose.waitForIdle()
        Thread.sleep(800)
        shot("quan-ly-mau")
        for (t in BuiltInTemplates.all) page.performScrollToNode(hasText(t.name))
    }

    @Test
    fun `huong dan Drive va Gemini du buoc, du nut`() {
        compose.setContent {
            root = LocalView.current
            TetherTheme(false) {
                androidx.compose.material3.Surface {
                    androidx.compose.foundation.lazy.LazyColumn {
                        item { SetupSteps(driveSteps("com.tetherlut", "AA:BB:CC")) }
                        item { SetupSteps(geminiSteps()) }
                    }
                }
            }
        }
        shot("huong-dan-1")
        for (b in listOf("Tạo project", "Mở Drive API", "Mở Branding", "Mở Audience", "Chép tên gói", "Chép SHA-1", "Mở Clients", "Mở AI Studio")) {
            compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(b) and hasClickAction())
            compose.onNode(hasText(b) and hasClickAction()).assertIsEnabled()
        }
        shot("huong-dan-2")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Mở Clients"))
        compose.onNode(hasText("Mở Clients") and hasClickAction()).performClick()
        val opened = shadowOf(app).nextStartedActivity
        assertEquals("https://console.cloud.google.com/auth/clients", opened?.dataString)
    }
}
