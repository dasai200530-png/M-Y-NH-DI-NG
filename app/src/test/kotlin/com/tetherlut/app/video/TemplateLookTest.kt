package com.tetherlut.app.video

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.tetherlut.edit.video.FitMode
import com.tetherlut.edit.video.template.BuiltInTemplates
import com.tetherlut.edit.video.template.FrameStyle
import com.tetherlut.edit.video.template.TemplateRules
import com.tetherlut.edit.video.template.TemplateSlot
import com.tetherlut.edit.video.template.TextFont
import com.tetherlut.edit.video.template.TextPos
import com.tetherlut.edit.video.template.TextSize
import com.tetherlut.edit.video.template.VideoTemplate
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Vẽ thật khung và chữ của mọi mẫu; `-PshotDir=` để lưu ảnh ra xem. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class TemplateLookTest {
    private val w = 270
    private val h = 480

    private fun save(b: Bitmap, name: String) {
        val dir = System.getProperty("tetherlut.shotDir").orEmpty().ifEmpty { return }
        File(dir).mkdirs()
        File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun frame(style: FrameStyle) = checkNotNull(TemplateOverlays.frame(style, null, null, w, h))

    /** Vùng (theo tỉ lệ khung) có mực vẽ; null khi trống. */
    private fun ink(b: Bitmap): FloatArray? {
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        var l = b.width
        var t = b.height
        var r = -1
        var m = -1
        for (i in px.indices) if (Color.alpha(px[i]) > 200) {
            val x = i % b.width
            val y = i / b.width
            l = minOf(l, x)
            r = maxOf(r, x)
            t = minOf(t, y)
            m = maxOf(m, y)
        }
        return if (r < 0) null else floatArrayOf(l / b.width.toFloat(), t / b.height.toFloat(), (r + 1f) / b.width, (m + 1f) / b.height)
    }

    @Test
    fun everyFrameDrawsSomethingButLeavesTheFaceClear() {
        for (style in FrameStyle.entries - FrameStyle.NONE) {
            val f = frame(style)
            save(f, "khung-$style")
            assertTrue("$style trống", ink(f) != null)
            // Giữa khung hình, nơi mặt người thường đứng: không có gì che (VHS chỉ có vạch quét mờ).
            for (y in 28..62 step 2) for (x in 26..74 step 2) {
                val a = Color.alpha(f.getPixel(w * x / 100, h * y / 100))
                assertTrue("$style che mặt ở $x%, $y%: $a", a <= if (style == FrameStyle.VHS) 40 else 0)
            }
        }
        assertNull(TemplateOverlays.frame(FrameStyle.NONE, null, null, w, h))
    }

    @Test
    fun polaroidPaperIsSolidAroundItsWindow() {
        val f = frame(FrameStyle.POLAROID)
        val win = FrameStyle.POLAROID.window
        val inset = 0.012f
        for (k in 0..50) {
            val u = k / 50f
            for ((x, y) in listOf(u to win.top - inset, u to win.bottom + inset, win.left - inset to u, win.right + inset to u)) {
                assertEquals("giấy thủng ở $x, $y", 255, Color.alpha(f.getPixel((x * w).toInt().coerceIn(0, w - 1), (y * h).toInt().coerceIn(0, h - 1))))
            }
        }
    }

    @Test
    fun wordsStayInsideTheFrameForEveryFontSizeAndPlace() {
        // Dài nhất mà mẫu cho phép, có dấu cao và dấu dưới.
        val long = "Ngày ấy chúng mình đã đứng ở đây, giữa phố thật rộng và vui".take(TemplateRules.MAX_TEXT)
        for (style in FrameStyle.entries) for (font in TextFont.entries) for (size in TextSize.entries) for (pos in TextPos.entries) {
            val slot = TemplateSlot(text = long, textSize = size, textPos = pos)
            val t = VideoTemplate("x", "x", listOf(slot), frameStyle = style, font = font)
            val b = checkNotNull(ink(checkNotNull(TemplateOverlays.text(slot, t, w, h))))
            val at = "$style $font $size $pos: ${b.toList()}"
            assertTrue(at, b[0] >= 0.05f && b[2] <= 0.95f && b[1] >= 0.03f && b[3] <= 0.995f)
            if (style == FrameStyle.POLAROID && pos == TextPos.BOTTOM) assertTrue("đè lên ảnh, $at", b[1] >= style.window.bottom)
            if (style == FrameStyle.CINEMA && pos != TextPos.CENTER) assertTrue("đè dải đen, $at", b[1] >= 0.1f && b[3] <= 0.9f)
        }
    }

    @Test
    fun noWordsNoLayer() {
        val slot = TemplateSlot(text = "  ")
        assertNull(TemplateOverlays.text(slot, VideoTemplate("x", "x", listOf(slot)), w, h))
        assertNull(TemplateOverlays.forSlot(null, w, h))
    }

    @Test
    fun everyTemplatePlaysThroughAndHasACover() {
        val photos = List(6) { i -> fakePortrait(if (i % 3 == 2) 480 else 270, if (i % 3 == 2) 320 else 480, i) }
        for (t in BuiltInTemplates.all) {
            val picks = List(t.slots.size) { i -> photos[i % photos.size].let { it to FitMode.of(it.width, it.height, false) } }
            val painter = PreviewPainter.build(t, picks, w, h) { null }
            val total = painter.timeline.totalMs
            val cuts = t.slots.runningFold(0) { a, s -> a + s.durationMs }
            // Bìa, chữ đang hiện, giữa ô đầu, ngay sau lần đổi ảnh đầu, giữa ô giữa, gần cuối.
            val times = listOf(120.0, 500.0, cuts[1] * 0.6, cuts[1] + 90.0, cuts[t.slots.size / 2] + 700.0, total - 900.0)
            val sheet = Bitmap.createBitmap((w + 6) * times.size, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(sheet)
            for ((k, at) in times.withIndex()) {
                val f = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                painter.draw(Canvas(f), w.toFloat(), h.toFloat(), at)
                c.drawBitmap(f, (w + 6f) * k, 0f, null)
            }
            save(sheet, "mau-${t.id.removePrefix("builtin-")}")
            val cover = PreviewPainter.cover(t, photos[0] to FitMode.COVER, w, h) { null }
            save(cover, "bia-${t.id.removePrefix("builtin-")}")
            val px = IntArray(w * h).also { cover.getPixels(it, 0, w, 0, 0, w, h) }
            assertTrue("${t.id}: bìa trống", px.toSet().size > 200)
            painter.recycle()
        }
        // Ảnh nguồn thuộc bộ nhớ đệm chung, không được recycle.
        assertTrue(photos.none { it.isRecycled })
    }
}
