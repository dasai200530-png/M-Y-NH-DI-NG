package com.tetherlut.app.ui.share

import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.net.Uri
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.tetherlut.app.TetherApp
import com.tetherlut.app.ui.theme.TetherTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-port-420dpi")
class SocialPostTest {
    private val compose = createComposeRule()
    private val app: TetherApp get() = ApplicationProvider.getApplicationContext()
    private val registerActivity = object : ExternalResource() {
        override fun before() {
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(registerActivity).around(compose)

    private val photo = PostMedia(listOf("content://media/external/images/1"))
    private val video = PostMedia(listOf("content://media/external/video/2"), video = true)

    private fun install(pkg: String, mime: String? = null) {
        val pm = shadowOf(app.packageManager)
        pm.installPackage(PackageInfo().apply { packageName = pkg; applicationInfo = ApplicationInfo().apply { packageName = pkg; enabled = true } })
        if (mime == null) return
        val main = ComponentName(pkg, "$pkg.Share")
        pm.addActivityIfNotPresent(main)
        pm.addIntentFilterForActivity(main, IntentFilter(Intent.ACTION_SEND).apply { addCategory(Intent.CATEGORY_DEFAULT); addDataType(mime) })
    }

    @Test
    fun `chi hien app co tren may va nhan duoc thu can dang`() {
        assertEquals(emptyList<Any>(), SocialPost.installed(app, photo))
        install("com.zhiliaoapp.musically")
        install("com.google.android.youtube")
        install("com.facebook.katana")
        assertEquals(listOf(SocialApp.FACEBOOK, SocialApp.TIKTOK), SocialPost.installed(app, photo).map { it.first })
        assertEquals("com.zhiliaoapp.musically", SocialPost.installed(app, photo).last().second)
        assertEquals(listOf(SocialApp.FACEBOOK, SocialApp.TIKTOK, SocialApp.YOUTUBE), SocialPost.installed(app, video).map { it.first })
        // Có cả hai bản TikTok thì ưu tiên bản dùng ở Việt Nam.
        install("com.ss.android.ugc.trill")
        assertEquals("com.ss.android.ugc.trill", SocialPost.installed(app, video).first { it.first == SocialApp.TIKTOK }.second)
    }

    @Test
    fun `moi goi deu khai trong manifest`() {
        val text = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").map(::File).first { it.isFile }.readText()
        val declared = Regex("<package android:name=\"([^\"]+)\"").findAll(text).map { it.groupValues[1] }.toSet()
        assertEquals(declared, SocialApp.entries.flatMap { it.packages }.toSet())
    }

    @Test
    fun `mo dung app voi tep va chu thich, nho chu thich cho lan sau`() {
        shadowOf(app).checkActivities(true)
        install("com.facebook.katana", "image/*")
        val screen = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        SocialPost.post(screen, app, photo, "  Kỷ yếu 12A #kyyeu ", "Facebook", "com.facebook.katana")
        val sent = shadowOf(screen).nextStartedActivity
        assertEquals("com.facebook.katana", sent.`package`)
        assertEquals(Intent.ACTION_SEND, sent.action)
        assertEquals("image/*", sent.type)
        @Suppress("DEPRECATION")
        assertEquals(Uri.parse(photo.uris[0]), sent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
        assertTrue(sent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals(photo.uris[0], sent.clipData!!.getItemAt(0).uri.toString())
        val clip = app.getSystemService(ClipboardManager::class.java).primaryClip!!
        assertEquals("Kỷ yếu 12A #kyyeu", clip.getItemAt(0).text)
        assertEquals("Kỷ yếu 12A #kyyeu", SocialPost.lastCaption(app))
    }

    @Test
    fun `app khong nhan thi dua ra bang chon, khong bao da dang`() {
        shadowOf(app).checkActivities(true)
        val many = PostMedia(listOf("content://a/1", "content://a/2"))
        install("com.instagram.android", "image/*") // chỉ nhận một ảnh mỗi lần
        val pm = shadowOf(app.packageManager)
        val choose = ComponentName("android", "android.Chooser")
        pm.addActivityIfNotPresent(choose)
        pm.addIntentFilterForActivity(choose, IntentFilter(Intent.ACTION_CHOOSER).apply { addCategory(Intent.CATEGORY_DEFAULT) })
        val screen = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        SocialPost.post(screen, app, many, "", "Instagram", "com.instagram.android")
        assertEquals("Instagram không nhận 2 ảnh theo cách này, chọn app khác", ShadowToast.getTextOfLatestToast())
        val chooser = shadowOf(screen).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val inner = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND_MULTIPLE, inner.action)
        assertNull(inner.`package`)
        assertNull(inner.getStringExtra(Intent.EXTRA_TEXT))
        @Suppress("DEPRECATION")
        assertEquals(2, inner.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)!!.size)
    }

    @Test
    fun `bang dang co chu thich va cac app`() {
        var caption by mutableStateOf("")
        val picked = mutableListOf<String?>()
        lateinit var root: View
        val apps = listOf("Facebook", "Instagram", "TikTok", "Zalo", "Threads").map { n ->
            PostChoice(n, "x.$n", Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF2D8CFF.toInt()) })
        }
        compose.setContent {
            root = LocalView.current
            TetherTheme(false) { Surface { SocialPostForm(PostMedia(List(12) { "content://$it" }), caption, { caption = it }, apps) { picked += it?.name } } }
        }
        compose.onNode(hasSetTextAction()).performTextInput("Đà Lạt")
        assertEquals("Đà Lạt", caption)
        compose.onNodeWithText("Đăng 12 ảnh").assertIsDisplayed()
        compose.onNodeWithText("một phần", substring = true).assertExists()
        System.getProperty("tetherlut.shotDir").orEmpty().ifEmpty { null }?.let { dir ->
            compose.waitForIdle()
            val bmp = Bitmap.createBitmap(root.rootView.width, root.rootView.height, Bitmap.Config.ARGB_8888)
            compose.runOnUiThread { root.rootView.draw(android.graphics.Canvas(bmp)) }
            File(dir).mkdirs()
            File(dir, "dang.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        compose.onNodeWithText("TikTok").performClick()
        compose.onNodeWithText("App khác").performClick()
        assertEquals(listOf("TikTok", null), picked)
    }
}
