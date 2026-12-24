package com.tetherlut.app.beauty

import com.tetherlut.edit.inpaint.LamaFill
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ObjectFillerTest {
    private val w = 700
    private val h = 600
    private val red = 0xFFFF0000.toInt()
    private val logs = mutableListOf<String>()
    private val notices = mutableListOf<String>()

    private fun mask(l: Int, t: Int, r: Int, b: Int, w: Int = this.w, h: Int = this.h) =
        ByteArray(w * h) { if (it % w in l until r && it / w in t until b) -1 else 0 }

    /** Nền xám, vật đỏ. */
    private fun image(m: ByteArray) = IntArray(m.size) { if (m[it].toInt() != 0) red else 0xFF808080.toInt() }

    private open class Fake(val room: Boolean = true, val answer: () -> FloatArray) : LamaEngine {
        var runs = 0
        override fun hasRoom() = room
        override fun stop() = Unit
        override fun run(image: FloatArray, mask: FloatArray): FloatArray {
            runs++
            return answer()
        }
    }

    private fun green() = FloatArray(LamaFill.SIDE * LamaFill.SIDE * 3) { if (it / (LamaFill.SIDE * LamaFill.SIDE) == 1) 200f else 0f }

    private fun filler(e: LamaEngine) = ObjectFiller(e, { logs += it }, { notices += it })

    @Test fun `vat to dung LaMa`() = runBlocking {
        val m = mask(200, 150, 500, 420)
        val e = Fake { green() }
        val out = filler(e).fill(image(m), w, h, m)!!
        assertEquals(1, e.runs)
        val p = out[300 * w + 350]
        assertTrue("xanh từ mạng", (p shr 8 and 255) in 190..210 && (p shr 16 and 255) < 20)
        assertEquals("điểm ngoài vùng giữ nguyên", 0xFF808080.toInt(), out[10 * w + 10])
        assertTrue(notices.isEmpty())
    }

    @Test fun `vat nho va vung che qua nhieu dung PatchMatch`() {
        assertFalse(ObjectFiller.suitsLama(w, h, mask(100, 100, 150, 150)))
        assertFalse(ObjectFiller.suitsLama(w, h, mask(10, 10, 690, 400)))
        assertFalse(ObjectFiller.suitsLama(w, h, ByteArray(w * h)))
        assertTrue(ObjectFiller.suitsLama(w, h, mask(100, 100, 356, 200)))
        val e = Fake { green() }
        val m = mask(100, 100, 150, 150)
        val out = runBlocking { filler(e).fill(image(m), w, h, m)!! }
        assertEquals(0, e.runs)
        assertEquals(0xFF808080.toInt(), out[125 * w + 125])
    }

    @Test fun `LaMa loi thi quay ve PatchMatch va bao`() = runBlocking {
        val m = mask(200, 150, 500, 420)
        for (e in listOf(Fake { throw UnsatisfiedLinkError("x") }, Fake { FloatArray(3) }, Fake { green().also { it[LamaFill.SIDE * 200 + 200] = Float.NaN } })) {
            logs.clear()
            notices.clear()
            val out = filler(e).fill(image(m), w, h, m)!!
            assertEquals(1, e.runs)
            assertEquals(0xFF808080.toInt(), out[300 * w + 350])
            assertEquals(listOf(ObjectFiller.FAILED_MESSAGE), notices)
            assertEquals(1, logs.size)
        }
    }

    @Test fun `thieu bo nho thi khong chay LaMa`() = runBlocking {
        val m = mask(200, 150, 500, 420)
        val e = Fake(room = false) { green() }
        assertNotNull(filler(e).fill(image(m), w, h, m))
        assertEquals(0, e.runs)
        assertEquals(listOf(ObjectFiller.LOW_MEMORY_MESSAGE), notices)
    }

    @Test fun `vung lon hon muc cua PatchMatch van tra dung co`() = runBlocking {
        val bw = 2400
        val bh = 300
        val m = mask(1000, 100, 1100, 200, bw, bh)
        val out = filler(Fake { green() }).fill(image(m), bw, bh, m)!!
        assertEquals(bw * bh, out.size)
        assertEquals(0xFF808080.toInt(), out[150 * bw + 1050])
    }

    @Test fun `huy khi mang dang chay thi dung mang va khong va tiep`() = runBlocking {
        val m = mask(200, 150, 500, 420)
        val started = CountDownLatch(1)
        val stopped = CountDownLatch(1)
        val e = object : LamaEngine {
            override fun hasRoom() = true
            override fun stop() = stopped.countDown()
            override fun run(image: FloatArray, mask: FloatArray): FloatArray {
                started.countDown()
                check(stopped.await(10, TimeUnit.SECONDS)) { "không được dừng" }
                throw IllegalStateException("terminated")
            }
        }
        var result: IntArray? = null
        val job = launch(Dispatchers.Default) { result = filler(e).fill(image(m), w, h, m) }
        assertTrue(async(Dispatchers.IO) { started.await(10, TimeUnit.SECONDS) }.await())
        job.cancelAndJoin()
        assertEquals(0L, stopped.count)
        assertEquals(null, result)
        assertTrue("hủy không phải lỗi: $notices", notices.isEmpty())
    }

    @Test fun `tien do khong lui va ket thuc o 1`() = runBlocking {
        val m = mask(200, 150, 500, 420)
        val seen = mutableListOf<Float>()
        ObjectFiller(Fake { Thread.sleep(600); green() }, {}, {}, { synchronized(seen) { seen += it } }).let {
            kotlinx.coroutines.withContext(Dispatchers.Default) { it.fill(image(m), w, h, m) }
        }
        assertEquals(1f, seen.last(), 0f)
        assertEquals(seen.sorted(), seen)
        assertTrue("có nhích trong lúc mạng chạy", seen.count { it > 0f && it < LamaFill.NET_SHARE } >= 1)
    }
}
