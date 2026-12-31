package com.tetherlut.edit.remote

import com.tetherlut.edit.qr.QrEncoder
import com.tetherlut.edit.qr.QrReader
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class RemotePairTest {
    @Test
    fun `quet QR ra dung may chup`() {
        repeat(20) {
            val pair = RemotePair("192.168.43.1", 8790 + it % 10, RemoteCode.create())
            val m = QrEncoder.encode(pair.qrText())
            // Vẽ QR vào giữa một khung hình camera, mỗi ô 6 điểm.
            val cell = 6
            val w = 960
            val h = 720
            val x0 = (w - m.size * cell) / 2
            val y0 = (h - m.size * cell) / 2
            val px = IntArray(w * h) { i ->
                val x = (i % w - x0).floorDiv(cell)
                val y = (i / w - y0).floorDiv(cell)
                if (x in 0 until m.size && y in 0 until m.size && m[x, y]) 0xFF101010.toInt() else 0xFFE0E0E0.toInt()
            }
            assertEquals(pair, RemotePair.parse(QrReader.decode(px, w, h)!!))
        }
        assertNull(QrReader.decode(IntArray(100 * 100) { it * 7919 }, 100, 100))
    }

    @Test
    fun `ma nao cung quet duoc, ke ca ma lam bo doc nham goc`() {
        val alphabet = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
        val random = kotlin.random.Random(7)
        val missed = (1..600).map { String(CharArray(8) { alphabet[random.nextInt(alphabet.length)] }) }.filter { code ->
            val pair = RemotePair("192.168.43.1", 8790, code)
            val m = QrEncoder.encode(pair.qrText())
            val w = 300
            val px = IntArray(w * w) { i ->
                val x = (i % w - 27).floorDiv(6)
                val y = (i / w - 27).floorDiv(6)
                if (x in 0 until m.size && y in 0 until m.size && m[x, y]) 0xFF101010.toInt() else 0xFFE0E0E0.toInt()
            }
            QrReader.decode(px, w, w) != pair.qrText()
        }
        assertEquals(emptyList(), missed)
    }

    @Test
    fun `QR la hoac dia chi ngoai mang noi bo thi bo qua`() {
        for (bad in listOf(
            "", "https://example.com/?h=1", "WIFI:S:abc;;", "TETHERLUT-REMOTE:1",
            "TETHERLUT-REMOTE:1?h=8.8.8.8&p=8790&c=ABCD2345", "TETHERLUT-REMOTE:1?h=192.168.1.5&p=0&c=ABCD2345",
            "TETHERLUT-REMOTE:1?h=192.168.1.5&p=8790&c=ABC", "TETHERLUT-REMOTE:2?h=192.168.1.5&p=8790&c=ABCD2345",
        )) assertNull(RemotePair.parse(bad), bad)
    }

    @Test
    fun `go tay chap nhan chu thuong gach noi va thieu cong`() {
        val p = RemotePair("192.168.1.5", 8790, "ABCD2345")
        assertEquals(p, RemotePair.typed(" 192.168.1.5 ", "abcd-2345"))
        assertEquals(p, RemotePair.typed("192.168.1.5:8790", "ABCD 2345"))
        assertNull(RemotePair.typed("192.168.1", "ABCD2345"))
        assertNull(RemotePair.typed("192.168.1.5:1:2", "ABCD2345"))
        assertNull(RemotePair.typed("192.168.1.5", "ABCD234O")) // không có chữ O trong mã
        assertEquals("ABCD-2345", RemoteCode.pretty("ABCD2345"))
    }

    @Test
    fun `in ra chu khong lo ma`() = assertFalse("ABCD2345" in RemotePair("192.168.1.5", 8790, "ABCD2345").toString())
}

class RemoteWireTest {
    @Test
    fun `lenh la cua ban moi hon thi bo qua con goi hong thi bao loi`() {
        val newer = byteArrayOf(1) + """{"type":"hologram","x":1}""".toByteArray()
        assertNull(RemoteWire.decode(newer))
        assertNull(RemoteWire.decode(byteArrayOf(99, 1)))
        val extra = byteArrayOf(1) + """{"type":"shutter","timerS":3,"burst":5}""".toByteArray()
        assertEquals(RemoteMsg.Shutter(3), assertIs<Packet.Control>(RemoteWire.decode(extra)).msg)
        assertFailsWith<IOException> { RemoteWire.decode(ByteArray(0)) }
        assertFailsWith<IOException> { RemoteWire.decode(byteArrayOf(2, 0, 0)) }
        assertFailsWith<IOException> { RemoteWire.decode(byteArrayOf(3, 9, 1)) }
    }
}

class ShotReceiverTest {
    private val dir: File = Files.createTempDirectory("recv").toFile()
    private val r = ShotReceiver(dir)
    private fun left() = dir.listFiles()!!.size

    @Test
    fun `nhan du thi tra tep`() {
        r.start("../../a", 5)
        r.chunk(byteArrayOf(1, 2, 3))
        assertEquals(.6f, r.progress, 1e-6f)
        r.chunk(byteArrayOf(4, 5))
        val f = r.end(true)!!
        assertEquals(dir.canonicalFile, f.canonicalFile.parentFile)
        assertContentEquals(byteArrayOf(1, 2, 3, 4, 5), f.readBytes())
        assertNull(r.shotId)
    }

    @Test
    fun `thieu du lieu hay may kia bao loi thi khong de lai tep cut`() {
        r.start("a", 5)
        r.chunk(byteArrayOf(1))
        assertNull(r.end(true))
        r.start("a", 1)
        r.chunk(byteArrayOf(1))
        assertNull(r.end(false))
        r.start("a", 1)
        assertFailsWith<IOException> { r.chunk(byteArrayOf(1, 2)) }
        r.chunk(byteArrayOf(1)) // mảnh đến sau khi đã bỏ
        assertNull(r.end(true))
        r.start("a", 9)
        r.abort()
        assertEquals(0, left())
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ShootDeskTest {
    private val calls = ArrayList<String>()
    private val ticks = ArrayList<Int>()
    private val rig = object : ShootRig {
        override fun setMode(mode: ShotKind) { calls += "mode $mode" }
        override fun flip() { calls += "flip" }
        override fun zoom(ratio: Float) { calls += "zoom $ratio" }
        override fun focus(x: Float, y: Float) { calls += "focus" }
        override fun torch(on: Boolean) { calls += "torch $on" }
        override fun takePhoto() { calls += "photo" }
        override fun startRecording() { calls += "rec" }
        override fun stopRecording() { calls += "stop" }
    }

    private fun TestScope.desk(mode: ShotKind = ShotKind.PHOTO) = ShootDesk(rig, this) { ticks += it }.also {
        it.update { s -> s.copy(ready = true, mode = mode, canFlip = true, hasTorch = true, minZoom = .6f, maxZoom = 10f) }
    }

    @Test
    fun `hen gio dem tung giay roi chup dung mot tam`() = runTest {
        val d = desk()
        d.handle(RemoteMsg.Shutter(3))
        runCurrent()
        assertEquals(3, d.status.value.countdown)
        d.handle(RemoteMsg.Shutter(0)) // bấm thêm lúc đang đếm
        d.handle(RemoteMsg.Flip)
        advanceTimeBy(2_001)
        assertEquals(1, d.status.value.countdown)
        assertTrue(calls.isEmpty())
        advanceTimeBy(1_000)
        assertEquals(listOf("photo"), calls)
        assertEquals(listOf(3, 2, 1), ticks)
        assertEquals(0, d.status.value.countdown)
        assertTrue(d.status.value.busy)
        d.handle(RemoteMsg.Shutter(0)) // chưa lưu xong
        assertEquals(1, calls.size)
        d.onPhotoDone()
        d.handle(RemoteMsg.Shutter(0))
        assertEquals(listOf("photo", "photo"), calls)
    }

    @Test
    fun `bam dung luc dang dem thi khong chup`() = runTest {
        val d = desk()
        d.handle(RemoteMsg.Shutter(10))
        advanceTimeBy(1_500)
        d.handle(RemoteMsg.Stop)
        advanceTimeBy(20_000)
        assertTrue(calls.isEmpty())
        assertEquals(0, d.status.value.countdown)
        d.handle(RemoteMsg.Shutter(3))
        advanceTimeBy(500)
        d.update { it.copy(ready = false) } // app máy chụp bị che
        advanceTimeBy(20_000)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `quay va dung`() = runTest {
        val d = desk(ShotKind.VIDEO)
        d.handle(RemoteMsg.Shutter())
        d.handle(RemoteMsg.Shutter())
        assertEquals(listOf("rec"), calls)
        d.onRecording(0)
        d.onRecording(400)
        assertEquals(0, d.status.value.recordedMs)
        d.onRecording(1_100)
        assertEquals(1_100, d.status.value.recordedMs)
        d.handle(RemoteMsg.SetMode(ShotKind.PHOTO))
        d.handle(RemoteMsg.Flip)
        d.handle(RemoteMsg.Zoom(99f)) // vẫn zoom được khi đang quay, nhưng không quá mức máy có
        d.handle(RemoteMsg.Stop)
        assertEquals(listOf("rec", "zoom 10.0", "stop"), calls)
        d.onRecordingEnded()
        assertFalse(d.status.value.recording)
        d.handle(RemoteMsg.Stop)
        assertEquals(3, calls.size)
        d.handle(RemoteMsg.SetMode(ShotKind.PHOTO))
        assertEquals("mode PHOTO", calls.last())
    }

    @Test
    fun `lenh sai hoac chua san sang thi bo qua`() = runTest {
        val d = desk()
        d.handle(RemoteMsg.Focus(2f, .5f))
        d.handle(RemoteMsg.Zoom(Float.NaN))
        d.handle(RemoteMsg.SetMode(ShotKind.PHOTO))
        d.update { it.copy(ready = false) }
        d.handle(RemoteMsg.Shutter())
        d.handle(RemoteMsg.Torch(true))
        assertTrue(calls.isEmpty())
    }
}
