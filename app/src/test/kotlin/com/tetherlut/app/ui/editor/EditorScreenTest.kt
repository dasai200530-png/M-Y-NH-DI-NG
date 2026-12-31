package com.tetherlut.app.ui.editor

import android.content.ComponentName
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.tetherlut.app.TetherApp
import com.tetherlut.app.ui.theme.TetherTheme
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.session.EditTarget
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.PhotoSource
import com.tetherlut.edit.session.SessionOps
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

/**
 * Màn Sửa ảnh thật với app, ViewModel và buổi chụp thật (chỉ thiếu GPU: vùng ảnh hiện câu báo máy không có GLES 3).
 * Kiểm phần nối dây: chạm, kéo trên màn hình phải ghi đúng vào buổi, và mở được mọi thẻ.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = TetherApp::class, qualifiers = "w412dp-h850dp-port-420dpi")
class EditorScreenTest {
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
    private lateinit var sessionId: String

    private fun open(target: EditTarget = EditTarget.PHOTO): EditorViewModel {
        sessionId = runBlocking {
            val s = app.repository.create("Thử")
            app.store.originalsDir(s.id).mkdirs()
            val bmp = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF8899AA.toInt()) }
            File(app.store.originalsDir(s.id), "a.jpg").outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            app.repository.addPhotos(s.id, listOf(Photo("a", "originals/a.jpg", "a.jpg", PhotoSource.LIBRARY, 1, 1)))
            s.id
        }
        val vm = EditorViewModel(app, SavedStateHandle(mapOf("sessionId" to sessionId, "photoId" to "a", "target" to target.name)))
        compose.setContent { TetherTheme(false) { EditorScreen(app, onBack = {}, onOpenLuts = {}, vm = vm) } }
        compose.waitUntilExactlyOneExists(hasText("Làm đẹp"), 10_000)
        return vm
    }

    private fun layer() = app.repository.observe(sessionId).value!!.photos.getValue("a").layer

    private fun tap(text: String) = compose.onNode(hasText(text) and hasClickAction()).performClick()

    private val slider = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)

    @Test
    fun `keo thanh thi ghi vao anh, hoan tac duoc`() {
        open()
        tap("Chỉnh")
        compose.onNodeWithContentDescription("Hoàn tác").assertIsNotEnabled()
        compose.onNode(slider).performTouchInput { swipeRight(startX = centerX, endX = right - 60f) }
        compose.waitUntil(5_000) { layer().values[Adjust.EXPOSURE] != null }
        assertTrue(layer().values.getValue(Adjust.EXPOSURE) > 30f)
        compose.waitUntilExactlyOneExists(hasContentDescription("Hoàn tác") and isEnabled(), 5_000)
        compose.onNodeWithContentDescription("Hoàn tác").performClick()
        compose.waitUntil(5_000) { layer().values[Adjust.EXPOSURE] == null }
    }

    @Test
    fun `mo duoc moi the va moi muc con, ke ca AI`() {
        val vm = open()
        compose.waitUntil(10_000) { vm.preview.value != null }
        val sections = mapOf(
            "Màu" to listOf("Tất cả"),
            "Chỉnh" to listOf("Cả ảnh", "Từng màu", "Theo vùng"),
            "Làm đẹp" to listOf("Mặt", "Dáng", "Da & áo", "Công cụ"),
            "Thêm" to listOf("Mẫu", "Màu phim", "Ánh sáng", "Chi tiết", "Xóa phông", "AI"),
            "Combo" to emptyList(),
            "Cắt" to emptyList(),
        )
        for ((tab, items) in sections) {
            tap(tab)
            compose.waitForIdle()
            for (i in items) {
                val pill = SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Tab)
                compose.onNode(hasText(i) and pill).performScrollTo().performClick()
                compose.waitForIdle()
            }
        }
        tap("Thêm")
        compose.waitForIdle()
        compose.onNodeWithText("AI thành phẩm (sửa vùng)").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `mau hieu ung, vung chinh, cat deu ghi vao anh`() {
        val vm = open()
        compose.waitUntil(10_000) { vm.preview.value != null }
        tap("Thêm")
        tap("Film")
        compose.waitUntil(5_000) { layer().values[Adjust.GRAIN] == 35f }
        tap("Chỉnh")
        tap("Theo vùng")
        tap("Vùng dải")
        compose.waitUntil(5_000) { layer().locals.size == 1 }
        tap("Cắt")
        tap("1:1")
        compose.waitUntil(5_000) { layer().crop != null }
        tap("Đặt lại")
        compose.waitUntil(5_000) { layer().crop?.isIdentity != false }
    }

    @Test
    fun `ve vung bang tay roi luu combo thi combo co vung do`() {
        val vm = open()
        compose.waitUntil(10_000) { vm.preview.value != null }
        tap("Chỉnh")
        tap("Theo vùng")
        tap("Tự vẽ")
        compose.waitUntilExactlyOneExists(hasContentDescription("Vẽ vùng"), 5_000)
        compose.onNodeWithContentDescription("Vẽ vùng").performTouchInput { swipeRight(startX = centerX - 60f, endX = centerX + 60f) }
        compose.waitUntil(5_000) { layer().locals.singleOrNull()?.strokes?.size == 1 }
        val p = layer().locals.single().strokes.single().points()
        assertTrue(p.toList().toString(), p[0] < 0.5f && p[p.size - 2] > 0.5f)
        compose.waitUntilExactlyOneExists(hasText("Tẩy") and isEnabled(), 5_000)
        tap("Xong")
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Vẽ vùng").assertDoesNotExist()
        compose.onNode(slider).performTouchInput { swipeRight(startX = centerX, endX = right - 60f) }
        compose.waitUntil(5_000) { layer().locals.single().exposure > 20f }
        val mine = layer().locals.single()
        vm.saveCombo("Có vùng", com.tetherlut.edit.session.ComboPart.entries.toSet())
        compose.waitUntil(5_000) { app.recipes.list().any { it.name == "Có vùng" } }
        assertEquals(listOf(mine), app.recipes.list().single { it.name == "Có vùng" }.layer.locals)
        // Hoàn tác từng nét như mọi thao tác khác.
        compose.onNodeWithContentDescription("Hoàn tác").performClick()
        compose.waitUntil(5_000) { layer().locals.single().exposure == 0f }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Hoàn tác").performClick()
        compose.waitUntil(5_000) { layer().locals.single().strokes.isEmpty() }
    }

    @Test
    fun `dang anh da luu con dung chinh thi dung luon ban do`() {
        val vm = open()
        compose.waitUntil(10_000) { vm.preview.value != null }
        val file = File(app.cacheDir, "da-luu.jpg").apply { writeBytes(byteArrayOf(1)) }
        runBlocking {
            val s = app.repository.observe(sessionId).value!!
            val key = com.tetherlut.app.render.RenderKeys.current(
                s, "a", app.withLuts { it.entries }, com.tetherlut.edit.logo.LogoLayout.photoKey(app.settings.get().logo),
            ) { null }
            val saved = com.tetherlut.edit.session.SavedInfo(android.net.Uri.fromFile(file).toString(), key, 5)
            app.repository.update(sessionId) { it.copy(photos = it.photos + ("a" to it.photos.getValue("a").copy(saved = saved))) }
            assertEquals(saved.uri, com.tetherlut.app.ui.editor.PhotoSaving.fresh(app, sessionId, "a"))
        }
        compose.onNodeWithContentDescription("Đăng").assertIsEnabled()
    }

    @Test
    fun `luu combo roi ap cho ca canh`() {
        open()
        tap("Thêm")
        tap("Film")
        compose.waitUntil(5_000) { layer().values.isNotEmpty() }
        tap("Combo")
        tap("Cả cảnh")
        compose.waitUntil(5_000) {
            SessionOps.sceneOf(app.repository.observe(sessionId).value!!, "a").layer.values[Adjust.GRAIN] == 35f
        }
        assertEquals(emptyMap<Adjust, Float>(), layer().values)
    }

    @Test
    fun `truoc sau an manh va, chinh tiep thi ve anh dang sua`() {
        val vm = open()
        tap("Chỉnh")
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Trước / Sau").performClick()
        compose.onNodeWithText("Ảnh gốc").assertIsDisplayed()
        compose.onNode(slider).performTouchInput { swipeRight(startX = centerX, endX = right - 60f) }
        compose.waitUntil(5_000) { vm.params.value!![Adjust.EXPOSURE] > 0f }
        compose.waitUntilExactlyOneExists(hasText("Trước / Sau"), 5_000)
    }

    @Test
    fun `sua ca buoi thi khong co the rieng cua anh`() {
        open(EditTarget.SESSION)
        compose.onNodeWithText("Sửa combo cả buổi").assertIsDisplayed()
        compose.onNodeWithText("LƯU").assertDoesNotExist()
        compose.onNodeWithText("Cắt").assertDoesNotExist()
        tap("Làm đẹp")
        compose.waitForIdle()
        compose.onNode(slider).performTouchInput { swipeRight(startX = 40f, endX = centerX) }
        compose.waitUntil(5_000) { app.repository.observe(sessionId).value!!.recipeLayer.values[Adjust.SKIN_SMOOTH] != null }
    }
}
