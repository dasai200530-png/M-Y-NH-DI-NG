package com.tetherlut.app.ui.film

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.tetherlut.app.TetherApp
import com.tetherlut.app.beauty.SkinModels
import com.tetherlut.app.film.FilmProbe
import com.tetherlut.app.ui.theme.TetherTheme
import com.tetherlut.app.video.VideoState
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.beauty.FaceBox
import com.tetherlut.edit.beauty.FaceData
import com.tetherlut.edit.beauty.SkinProb
import com.tetherlut.edit.film.FilmClip
import com.tetherlut.edit.film.FilmFit
import com.tetherlut.edit.film.FilmFrame
import com.tetherlut.edit.film.FilmProject
import com.tetherlut.edit.film.FilmStore
import com.tetherlut.edit.store.Recipe
import java.io.File
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

/** Màn phim thật với clip giả: chọn, cắt, tách, hoàn tác, màu, nhạc, khung đều phải tới đúng bản ghi trên đĩa. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = TetherApp::class, qualifiers = "w412dp-h850dp-port-420dpi")
class FilmScreenTest {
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
    private lateinit var sessionId: String
    private var qr: String? = null

    /** Clip giả: phong cảnh vẽ bằng tay, mặt trời chạy ngang theo thời gian. */
    private class FakeProbe(app: TetherApp) : FilmProbe(app, {}) {
        override suspend fun open(uri: Uri): FilmClip? {
            val n = uri.lastPathSegment?.toIntOrNull() ?: return null
            return FilmClip("c$n", uri.toString(), "C000$n.MP4", 4000L + n * 2000, 1920, 1080, hasAudio = n != 3, fps = if (n == 2) 100f else 25f)
        }

        override suspend fun readable(clip: FilmClip) = true

        override suspend fun frame(clip: FilmClip, ms: Long, edge: Int, exact: Boolean): Bitmap? {
            if (clip.name == "MAT.MP4") return null
            val w = edge
            val h = edge * 9 / 16
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            val top = listOf(0xFF2F6FB0, 0xFFE0843C, 0xFF38507A, 0xFF7FB7D6)[clip.name.filter { it.isDigit() }.toInt() % 4].toInt()
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.shader = LinearGradient(0f, 0f, 0f, h * 0.7f, top, 0xFFF3D9B0.toInt(), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
            p.shader = null
            p.color = 0xFFFFE9A8.toInt()
            c.drawCircle(w * (0.2f + 0.6f * ms / clip.durationMs), h * 0.35f, h * 0.09f, p)
            p.color = 0xFF2C4A36.toInt()
            c.drawOval(-w * 0.2f, h * 0.55f, w * 0.7f, h * 1.4f, p)
            p.color = 0xFF3C6448.toInt()
            c.drawOval(w * 0.35f, h * 0.65f, w * 1.3f, h * 1.5f, p)
            p.color = Color.WHITE
            c.drawRect(w * 0.47f, h * 0.55f, w * 0.53f, h * 0.8f, p)
            return b
        }
    }

    /** Bộ nhận dạng giả: không thấy mặt; [person] thì coi cả khung là da. */
    private class FakeModels(private val person: Boolean) : SkinModels {
        @Volatile var asked = 0
        override fun warm() = Unit
        override fun boxes(frame: Bitmap) = emptyList<FaceBox>()
        override fun face(frame: Bitmap, near: FaceBox): FaceData? = null
        override fun skin(square: Bitmap): SkinProb {
            asked++
            return SkinProb(256, 256, FloatArray(256 * 256) { if (person) 1f else 0f })
        }

        override fun release() = Unit
    }

    private var models = FakeModels(person = false)

    private fun open(start: FilmProject?, wait: Boolean = true): FilmViewModel {
        sessionId = runBlocking { app.repository.create("Đà Lạt").id }
        if (start != null) FilmStore(app.store.sessionDir(sessionId)).save(start)
        val vm = FilmViewModel(app, SavedStateHandle(mapOf("sessionId" to sessionId)), FakeProbe(app), models)
        compose.setContent {
            root = LocalView.current
            TetherTheme(false) { FilmScreen(app, onBack = {}, onOpenLuts = {}, onOpenQr = { _, id -> qr = id }, vm = vm) }
        }
        compose.waitUntil(10_000) { vm.loaded.value && vm.library.value != null }
        if (wait && start != null) until { vm.still.value != null || vm.clipError.value != null }
        compose.waitForIdle()
        return vm
    }

    /** Chờ cả những việc có `delay` trên luồng chính: đồng hồ của Robolectric chỉ chạy khi được đẩy. */
    private fun until(done: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        done()
    }

    private fun clip(n: Int) = runBlocking { checkNotNull(FakeProbe(app).open(Uri.parse("content://clip/$n"))) }
    private fun film(vararg n: Int) = FilmProject(clips = n.map(::clip))
    private fun disk() = FilmStore(app.store.sessionDir(sessionId)).load()
    private fun act(f: () -> Unit) {
        compose.runOnUiThread(f)
        compose.waitForIdle()
    }

    private fun shot(name: String) {
        val dir = System.getProperty("tetherlut.shotDir").orEmpty().ifEmpty { return }
        Thread.sleep(700)
        compose.waitForIdle()
        val view = root.rootView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bmp)) }
        File(dir).mkdirs()
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun tab(name: String) = compose.onNode(hasText(name) and hasClickAction()).performClick()

    @Test
    fun `chua co clip thi moi them, clip hong thi bao`() {
        val vm = open(null)
        compose.onNodeWithText("Thư viện").assertIsEnabled()
        compose.onNodeWithText("TẠO").assertIsNotEnabled()
        shot("phim-trong")
        act { vm.import(listOf(Uri.parse("content://clip/hong"))) }
        assertEquals(0, vm.film.value.clips.size)
        act { vm.import(listOf(Uri.parse("content://clip/1"), Uri.parse("content://clip/2"), Uri.parse("content://clip/hong"))) }
        compose.waitUntil(5_000) { vm.film.value.clips.size == 2 }
        compose.onNodeWithText("TẠO").assertIsEnabled()
        compose.waitUntil(5_000) { disk().clips.size == 2 }
    }

    @Test
    fun `cat, tach, doi cho, hoan tac`() {
        val vm = open(film(1, 2, 3))
        shot("phim-cat")
        compose.onNodeWithContentDescription("Clip 1").assertIsSelected()
        // Tách ở giây 3 của clip 1 (dài 6 giây).
        act { vm.seek(3000) }
        compose.onNodeWithText("Tách đôi").performClick()
        assertEquals(listOf(3000L, 3000L, 8000L, 10000L), vm.film.value.clips.map { it.playMs })
        compose.onNodeWithContentDescription("Clip 2").assertIsSelected()
        compose.onNodeWithText("Ra sau").performScrollTo().performClick()
        assertEquals(listOf("c1", "c2"), vm.film.value.clips.map { it.id }.take(2))
        compose.onNodeWithContentDescription("Clip 3").assertIsSelected()
        compose.onNodeWithText("Có tiếng").performScrollTo().performClick()
        assertTrue(vm.film.value.clips[2].muted)
        compose.onNodeWithText("Xóa").performScrollTo().performClick()
        assertEquals(listOf("c1", "c2", "c3"), vm.film.value.clips.map { it.id })
        // Clip 3 không có tiếng sẵn: nút tiếng bị khóa.
        compose.onNodeWithText("Không tiếng").performScrollTo().assertIsNotEnabled()
        repeat(4) { compose.onNodeWithContentDescription("Hoàn tác").performClick() }
        assertEquals(film(1, 2, 3), vm.film.value)
        compose.onNodeWithContentDescription("Hoàn tác").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Làm lại").performClick()
        assertEquals(4, vm.film.value.clips.size)
        compose.waitUntil(5_000) { disk() == vm.film.value }
    }

    @Test
    fun `keo dau clip chi ghi khi tha tay`() {
        val vm = open(film(1, 2))
        act { vm.dragTrim("c1", 1000, 6000) }
        act { vm.dragTrim("c1", 2000, 6000) }
        assertEquals(2000, vm.film.value.clips[0].inMs)
        assertEquals(0, vm.head.value)
        assertFalse(vm.history.value.canUndo)
        act { vm.commitDraft("cắt") }
        assertTrue(vm.history.value.canUndo)
        // Kéo đầu cuối thì đứng ở khung cuối của đúng clip đó.
        act { vm.dragTrim("c1", 2000, 5000) }
        assertEquals(2960, vm.head.value)
        act { vm.commitDraft("cắt") }
        act { vm.undo() }
        assertEquals(6000, vm.film.value.clips[0].outMs)
        act { vm.seek(1000) }
        act { vm.cutHere(before = false) }
        assertEquals(2000L to 3000L, vm.film.value.clips[0].let { it.inMs to it.outMs })
    }

    @Test
    fun `toc do, vi tri hinh va khung`() {
        val vm = open(film(1, 2))
        tab("Tốc độ")
        compose.onNodeWithText("0,5x").performClick()
        assertEquals(12000, vm.film.value.clips[0].playMs)
        compose.onNode(hasText("làm chậm sẽ bị giật", substring = true)).assertExists() // 25 hình/giây
        shot("phim-toc-do")
        act { vm.select(1) }
        compose.onNodeWithText("0,25x").performClick()
        compose.onNode(hasText("làm chậm sẽ bị giật", substring = true)).assertDoesNotExist() // 100 hình/giây
        tab("Vị trí hình")
        compose.onNodeWithText("Trái / phải").assertExists()
        act { vm.dragFocus(0.1f, sideways = true) }
        act { vm.commitDraft("x") }
        assertEquals(0.1f, vm.film.value.clips[1].focusX)
        shot("phim-vi-tri")
        tab("Khung")
        compose.onNodeWithText("Nền mờ").performClick()
        assertEquals(FilmFit.BLUR, vm.film.value.fit)
        shot("phim-khung-mo")
        compose.onNodeWithText("16:9").performClick()
        assertEquals(FilmFrame.WIDE, vm.film.value.frame)
        shot("phim-khung-ngang")
        tab("Cắt ghép")
        compose.onNode(hasText("vừa khít khung 16:9", substring = true)).assertExists()
    }

    @Test
    fun `mau, chinh, combo cua anh dung lai cho phim`() {
        app.recipes.save(Recipe("Da đẹp", EditLayer(values = mapOf(Adjust.EXPOSURE to 12f, Adjust.SKIN_SMOOTH to 40f, Adjust.FACE_SLIM to 30f))))
        val vm = open(film(1, 2))
        tab("Màu")
        compose.onNodeWithText("Mặc định").assertDoesNotExist()
        compose.onNodeWithText("Bắt chước màu").assertDoesNotExist()
        shot("phim-mau")
        val first = compose.onNode(hasText("Gốc") and hasClickAction())
        first.assertIsSelected()
        tab("Chỉnh")
        act {
            vm.sliderPressed()
            vm.drag(Adjust.CONTRAST, 20f)
        }
        assertEquals(20f, vm.params.value[Adjust.CONTRAST])
        assertFalse(vm.history.value.canUndo)
        act { vm.commitDrag() }
        assertTrue(vm.history.value.canUndo)
        shot("phim-chinh")
        tab("Hiệu ứng")
        shot("phim-hieu-ung")
        tab("Combo")
        compose.onNodeWithText("Cho ảnh sau").assertDoesNotExist()
        compose.waitUntilAtLeastOneExists(hasText("Da đẹp"), 5_000)
        compose.onNodeWithText("Da đẹp").performClick()
        assertEquals(12f, vm.params.value[Adjust.EXPOSURE])
        assertEquals(40f, vm.params.value[Adjust.SKIN_SMOOTH])
        assertEquals(0f, vm.params.value[Adjust.FACE_SLIM]) // bóp mặt không áp cho video
        compose.onNode(hasText("Video không dùng được: Thon mặt", substring = true)).assertExists()
        shot("phim-combo")
    }

    @Test
    fun `lam dep - chi do khung dang dung, noi ro khi khung khong co nguoi`() {
        val vm = open(film(1, 2))
        assertEquals("chưa bật thì không chạy bộ nhận dạng", 0, models.asked)
        tab("Chỉnh")
        tab("Làm đẹp")
        compose.onNode(hasText("chỉ có cho ảnh", substring = true)).assertExists()
        shot("phim-lam-dep")
        act { vm.drag(Adjust.SKIN_SMOOTH, 45f) }
        act { vm.commitDrag() }
        until { vm.noSkin.value }
        compose.onNode(hasText("không thấy da hay mặt người", substring = true)).assertExists()
        val once = models.asked
        // Kéo thêm thì dùng lại kết quả đã đo của khung này.
        act { vm.drag(Adjust.SKIN_WHITEN, 20f) }
        act { vm.commitDrag() }
        val end = System.nanoTime() + 600_000_000L
        until { System.nanoTime() > end }
        assertEquals(once, models.asked)
        act { vm.seek(1000) }
        until { models.asked > once && vm.noSkin.value }
        shot("phim-lam-dep-khong-nguoi")
        compose.waitUntil(5_000) { disk().look.values[Adjust.SKIN_SMOOTH] == 45f }
    }

    @Test
    fun `lam dep - khung co nguoi thi nhac tao video lau hon`() {
        models = FakeModels(person = true)
        val vm = open(film(1))
        tab("Chỉnh")
        tab("Làm đẹp")
        act { vm.drag(Adjust.SKIN_SMOOTH, 45f) }
        act { vm.commitDrag() }
        until { models.asked > 0 }
        compose.waitForIdle()
        assertFalse(vm.noSkin.value)
        compose.onNode(hasText("Tạo video sẽ lâu hơn", substring = true)).assertExists()
    }

    @Test
    fun `nhac co san, do to va bo nhac`() {
        val vm = open(film(1))
        tab("Nhạc")
        compose.onNode(hasText("Phố đêm") and hasClickAction()).performScrollTo().performClick()
        assertEquals("pho-dem", vm.film.value.music?.track)
        act { vm.dragMusic { it.copy(volume = 0.3f) } }
        act { vm.commitDraft("độ to") }
        shot("phim-nhac")
        compose.onNode(hasText("Chuyến đi") and hasClickAction()).performScrollTo().performClick()
        assertEquals("đổi bài thì giữ độ to", 0.3f, vm.film.value.music!!.volume, 0f)
        compose.onNodeWithText("Không nhạc").performScrollTo().performClick()
        assertNull(vm.film.value.music)
    }

    @Test
    fun `clip mat thi noi ro ten`() {
        val vm = open(FilmProject(clips = listOf(clip(1).copy(name = "MAT.MP4"))))
        compose.onNode(hasText("Không mở được MAT.MP4", substring = true)).assertExists()
    }

    @Test
    fun `bam tao khi tep goc khong mo duoc thi bao loi tai cho`() {
        val vm = open(film(1))
        assertNotNull(vm.still.value)
        act { assertTrue(vm.create()) }
        compose.waitUntil(10_000) { vm.state.value is VideoState.Failed }
        compose.onNode(hasText("Không mở được C0001.MP4", substring = true)).assertExists()
        shot("phim-loi")
        act { vm.acknowledge() }
        compose.onNodeWithText("Tách đôi").assertExists()
    }

    @Test
    @Config(qualifiers = "w900dp-h412dp-land-420dpi")
    fun `man hinh ngang`() {
        open(film(1, 2, 3))
        shot("phim-ngang")
        compose.onNodeWithText("Tách đôi").assertExists()
        compose.onNode(hasContentDescription("Phát thử")).assertExists()
    }
}
