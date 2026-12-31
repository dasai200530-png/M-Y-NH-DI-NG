package com.tetherlut.app.film

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import com.tetherlut.app.beauty.SkinModels
import com.tetherlut.edit.beauty.CropRect
import com.tetherlut.edit.beauty.FaceBox
import com.tetherlut.edit.beauty.FaceData
import com.tetherlut.edit.beauty.LiveSkin
import com.tetherlut.edit.beauty.SkinProb
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Lịch đo mặt và tách da của [FilmSkin], với bộ nhận dạng giả. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class FilmSkinTest {
    private val w = 180
    private val h = 320
    private val all = CropRect(0, 0, w, h)

    /** Khung nền xanh, nửa dưới là da; [shift] làm đổi hẳn cảnh. */
    private fun frame(shift: Boolean = false): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
        val c = Canvas(it)
        c.drawColor(if (shift) 0xFFF4F4F4.toInt() else 0xFF284A66.toInt())
        c.drawRect(0f, h / 2f, w.toFloat(), h.toFloat(), Paint().apply { color = 0xFFC89678.toInt() })
    }

    private open class Fake : SkinModels {
        val finds = AtomicInteger()
        val cuts = AtomicInteger()
        override fun warm() = Unit
        override fun boxes(frame: Bitmap): List<FaceBox> = emptyList<FaceBox>().also { finds.incrementAndGet() }
        override fun face(frame: Bitmap, near: FaceBox): FaceData? = null
        override fun skin(square: Bitmap): SkinProb {
            assertEquals(256, square.width)
            assertEquals(256, square.height)
            cuts.incrementAndGet()
            return SkinProb(256, 256, FloatArray(256 * 256) { if (it / 256 >= 128) 1f else 0f })
        }

        override fun release() = Unit
    }

    private fun LiveSkin.at(x: Int, y: Int) = masks.skin[y * w + x].toInt() and 255

    @Test
    fun `tao video - khung dau da co du mat na, bo tach chi chay vai khung mot lan`() {
        val m = Fake()
        FilmSkin(m, live = false).use { s ->
            val first = s.update(frame(), all)!!
            assertTrue(first.at(90, 250) > 240)
            assertEquals(0, first.at(90, 60))
            repeat(23) { s.update(frame(), all) }
        }
        assertTrue("tách ${m.cuts.get()} lần cho 24 khung", m.cuts.get() in 4..7)
        assertTrue("dò ${m.finds.get()} lần", m.finds.get() in 5..7)
    }

    @Test
    fun `doi canh thi tach lai ngay`() {
        val m = Fake()
        FilmSkin(m, live = false).use { s ->
            s.update(frame(), all)
            s.update(frame(), all)
            assertEquals(1, m.cuts.get())
            assertTrue(s.update(frame(shift = true), all)!!.at(90, 250) > 240)
            assertEquals(2, m.cuts.get())
        }
    }

    @Test
    fun `tao video ma mo hinh loi thi nem loi, khong am tham bo qua`() {
        val m = object : Fake() {
            override fun skin(square: Bitmap): SkinProb = throw UnsatisfiedLinkError("x")
        }
        val e = runCatching { FilmSkin(m, live = false).use { it.update(frame(), all) } }.exceptionOrNull()
        assertTrue("$e", e is SkinFailure && e.cause is UnsatisfiedLinkError)
    }

    private fun await(s: FilmSkin) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!s.wants()) {
            check(System.nanoTime() < end) { "đo mãi không xong" }
            Thread.sleep(5)
        }
    }

    @Test
    fun `phat thu - khong bao gio cho, dung mat na gan nhat`() {
        val gate = CountDownLatch(1)
        val m = object : Fake() {
            override fun boxes(frame: Bitmap): List<FaceBox> {
                gate.await(10, TimeUnit.SECONDS)
                return super.boxes(frame)
            }
        }
        FilmSkin(m, live = true).use { s ->
            assertTrue(s.wants())
            assertNull(s.update(frame(), all))
            assertFalse("đang đo khung trước", s.wants())
            gate.countDown()
            await(s)
            val now = assertNotNull(s.current()).let { s.current()!! }
            assertTrue(now.at(90, 250) > 240)
            assertSame(now, s.update(frame(), all))
            // Sang clip khác: mặt nạ cũ bỏ ngay, kết quả đo dở của clip cũ cũng bỏ.
            s.drop()
            assertNull(s.current())
            await(s)
            assertNull(s.current())
        }
    }

    @Test
    fun `phat thu ma loi thi bao mot lan roi thoi`() {
        val told = AtomicInteger()
        val m = object : Fake() {
            override fun skin(square: Bitmap): SkinProb = throw IllegalStateException("x")
        }
        FilmSkin(m, live = true, onError = { told.incrementAndGet() }).use { s ->
            assertTrue(s.wants())
            s.update(frame(), all)
            val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
            while (told.get() == 0 && System.nanoTime() < end) {
                assertFalse(s.wants())
                Thread.sleep(5)
            }
            repeat(3) { assertFalse(s.wants()) }
            assertEquals(1, told.get())
            assertNull(s.current())
        }
    }

    @Test
    fun `co khung dem do va vung that cua clip`() {
        assertEquals(360 to 640, FilmSkin.size(1080, 1920))
        assertEquals(640 to 360, FilmSkin.size(1920, 1080))
        assertEquals(200 to 100, FilmSkin.size(200, 100))
        assertEquals(CropRect(0, 219, 360, 202), FilmSkin.scaled(CropRect(0, 657, 1080, 607), 1080, 1920, 360, 640))
        val still = FilmSkin.still(Fake(), Bitmap.createScaledBitmap(frame(), 540, 960, false), CropRect(0, 0, 540, 960))!!
        assertEquals(360, still.masks.w)
        assertEquals(640, still.masks.h)
    }
}
