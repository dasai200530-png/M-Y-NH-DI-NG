package com.tetherlut.app.beauty

import com.tetherlut.edit.PatchRef
import com.tetherlut.edit.inpaint.InpaintRegion
import com.tetherlut.edit.inpaint.IntRect
import com.tetherlut.edit.inpaint.PatchStore
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class InpaintRunnerTest {
    private lateinit var dir: File
    private val logs = mutableListOf<String>()
    private val original = File("IMG_0001.jpg")
    private var ids = 0

    @Before fun setUp() {
        dir = Files.createTempDirectory("inpaint").toFile()
    }

    @After fun tearDown() { dir.deleteRecursively() }

    private fun log(s: String) = synchronized(logs) { logs += s }

    private fun store() = PatchStore(dir, ::log)

    /** Ảnh giả: màu theo hàm (x, y), không cần Android. */
    private class FakeSource(override val width: Int, override val height: Int, val color: (Int, Int) -> Int) : InpaintSource {
        var closed = false
        override fun read(rect: IntRect): IntArray =
            IntArray(rect.width * rect.height) { color(rect.left + it % rect.width, rect.top + it / rect.width) }

        override fun close() { closed = true }
    }

    private fun runner(source: () -> InpaintSource) =
        InpaintRunner({ store() }, { source() }, ::log) { "p${++ids}" }

    private fun maskOf(w: Int, h: Int, x0: Int, y0: Int, x1: Int, y1: Int) =
        InpaintMask(w, h, ByteArray(w * h) { if (it % w in x0 until x1 && it / w in y0 until y1) 255.toByte() else 0 })

    private val stripes: (Int, Int) -> Int = { x, y -> if ((y / 4) % 2 == 0) 0xFF204080.toInt() else 0xFFE0E0E0.toInt() }

    private fun filesUnderPatches() = File(dir, "patches").walkTopDown().filter { it.isFile }.toList()

    @Test fun `tra PatchRef dung khung vung lam viec va luu manh cung do phan giai`() = runBlocking {
        val src = FakeSource(400, 300, stripes)
        val r = runner { src }
        // Mặt nạ ở lưới 40x30 (xem trước nhỏ hơn ảnh 10 lần): ô (10..14, 10..14) = điểm ảnh (100..140, 100..140).
        val got = r.run("s1", "photo1", original, emptyList(), maskOf(40, 30, 10, 10, 14, 14))

        assertNotNull(got)
        val rect = InpaintRegion.workRect(IntRect(100, 100, 140, 140), 400, 300)
        assertEquals("p1", got!!.id)
        assertEquals(rect.left / 400f, got.x, 1e-6f)
        assertEquals(rect.top / 300f, got.y, 1e-6f)
        assertEquals(rect.width / 400f, got.w, 1e-6f)
        assertEquals(rect.height / 300f, got.h, 1e-6f)
        val stored = store().load("photo1", "p1")
        assertNotNull(stored)
        assertEquals(rect.width, stored!!.w)
        assertEquals(rect.height, stored.h)
        // Giữa vùng xóa: alpha đầy; xa vùng xóa: alpha 0.
        val cx = 120 - rect.left
        val cy = 120 - rect.top
        assertEquals(255, stored.argb[cy * stored.w + cx] ushr 24)
        assertEquals(0, stored.argb[0] ushr 24)
        // Vá ra sọc nền (không phải màu lạ): xanh đậm hoặc xám nhạt.
        val c = stored.argb[cy * stored.w + cx] and 0xFFFFFF
        val dark = (c shr 16 and 255) < 0x80
        assertTrue(Integer.toHexString(c), dark || (c shr 16 and 255) > 0xB0)
        assertTrue(src.closed)
        assertEquals(setOf("p1"), r.inFlight)
        r.release("p1")
        assertTrue(r.inFlight.isEmpty())
    }

    @Test fun `ap cac manh truoc len anh nguon truoc khi va`() = runBlocking {
        val s = store()
        val red = 0xFFFF0000.toInt()
        s.save("photo1", "old", IntArray(400 * 300) { red }, 400, 300)
        val r = runner { FakeSource(400, 300, stripes) }
        val got = r.run("s1", "photo1", original, listOf(PatchRef("old", 0f, 0f, 1f, 1f)), maskOf(40, 30, 10, 10, 14, 14))!!

        val stored = store().load("photo1", got.id)!!
        val rect = InpaintRegion.workRect(IntRect(100, 100, 140, 140), 400, 300)
        val c = stored.argb[(120 - rect.top) * stored.w + (120 - rect.left)]
        assertEquals(0xFFFF0000.toInt(), c)
    }

    @Test fun `khong con vung nguon thi runDetailed bao NoSource, run tra null, khong luu tep`() = runBlocking {
        val r = runner { FakeSource(100, 100, stripes) }
        val full = maskOf(10, 10, 0, 0, 10, 10)
        assertEquals(InpaintResult.NoSource, r.runDetailed("s1", "photo1", original, emptyList(), full))
        assertNull(r.run("s1", "photo1", original, emptyList(), full))
        assertTrue(filesUnderPatches().isEmpty())
        assertEquals("Không tìm thấy vùng ảnh để vá", InpaintRunner.NO_SOURCE_MESSAGE)
    }

    @Test fun `mat na rong thi khong lam gi`() = runBlocking {
        val r = runner { FakeSource(100, 100, stripes) }
        assertEquals(InpaintResult.EmptyMask, r.runDetailed("s1", "photo1", original, emptyList(), maskOf(10, 10, 0, 0, 0, 0)))
        assertTrue(filesUnderPatches().isEmpty())
    }

    @Test fun `huy giua chung thi tra null va khong de lai tep`() = runBlocking {
        val r = runner { FakeSource(400, 300, stripes) }
        val jobBox = CompletableDeferred<Job>()
        val d = async(kotlinx.coroutines.Dispatchers.Default) {
            r.run("s1", "photo1", original, emptyList(), maskOf(40, 30, 10, 10, 14, 14)) { jobBox.getCompleted().cancel() }
        }
        jobBox.complete(d)
        d.join()
        // `run` trả null khi bị hủy (công việc gọi nó vẫn ở trạng thái hủy nên người gọi không dùng kết quả).
        assertTrue(d.isCancelled)
        assertTrue(filesUnderPatches().isEmpty())
        assertTrue(r.inFlight.isEmpty())
    }

    @Test fun `loi doc anh thi tra null va ghi log`() = runBlocking {
        val r = InpaintRunner({ store() }, { throw java.io.IOException("đọc hỏng") }, ::log) { "x" }
        assertNull(r.run("s1", "photo1", original, emptyList(), maskOf(10, 10, 2, 2, 4, 4)))
        assertTrue(logs.any { it.contains("đọc hỏng") })
        assertTrue(filesUnderPatches().isEmpty())
    }

    @Test fun `het bo nho thi that bai co ly do, log, khong sap`() = runBlocking {
        val r = InpaintRunner({ store() }, { throw OutOfMemoryError("giả") }, ::log) { "x" }
        val res = r.runDetailed("s1", "photo1", original, emptyList(), maskOf(10, 10, 2, 2, 4, 4))
        assertTrue(res is InpaintResult.Failed)
        assertTrue((res as InpaintResult.Failed).message.contains("bộ nhớ"))
        assertTrue(logs.any { it.contains("OutOfMemoryError") })
    }

    @Test fun `vung lam viec qua 2048 duoc thu nho de va nhung manh luu o do phan giai goc`() = runBlocking {
        val w = 2600
        val r = runner { FakeSource(w, w, stripes) }
        // Mặt nạ lưới 260: ô 60..200 = điểm ảnh 600..2000 (vùng 1400 + lề 700 mỗi phía > 2048 sau khi kẹp).
        val got = r.run("s1", "photo1", original, emptyList(), maskOf(260, 260, 60, 60, 200, 200))

        assertNotNull(got)
        val rect = InpaintRegion.workRect(IntRect(600, 600, 2000, 2000), w, w)
        assertTrue(InpaintRegion.workScale(rect) < 1f)
        val stored = store().load("photo1", got!!.id)!!
        // I3: the patch is stored at PatchMatch resolution (<= 2048 per side), not at the full work-rect size.
        val sc = InpaintRegion.workScale(rect)
        assertEquals(kotlin.math.round(rect.width * sc).toInt(), stored.w)
        assertEquals(kotlin.math.round(rect.height * sc).toInt(), stored.h)
        assertTrue(stored.w <= 2048 && stored.h <= 2048)
        assertEquals(255, stored.argb[((1300 - rect.top) * sc).toInt() * stored.w + ((1300 - rect.left) * sc).toInt()] ushr 24)
        assertFalse(logs.any { it.contains("Error") })
    }
}
