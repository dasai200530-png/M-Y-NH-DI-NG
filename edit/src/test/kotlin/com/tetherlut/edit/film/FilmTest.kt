package com.tetherlut.edit.film

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditJson
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.video.PxRect
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.io.path.createTempDirectory
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.Test

class FilmTest {
    private fun clip(id: String, ms: Long = 10_000, w: Int = 1920, h: Int = 1080, fps: Float? = 25f) =
        FilmClip(id, "content://x/$id", "$id.MP4", ms, w, h, hasAudio = true, fps = fps)

    private fun film(vararg c: FilmClip) = FilmProject(clips = c.toList())

    @Test
    fun `dong thoi gian tinh ca toc do`() {
        val p = film(clip("a").copy(inMs = 2000, outMs = 6000), clip("b").copy(speed = 0.5f, outMs = 3000), clip("c"))
        assertEquals(4000 + 6000 + 10_000L, p.totalMs)
        assertEquals(FilmSpot(0, 2000), FilmOps.at(p, -5))
        assertEquals(FilmSpot(0, 5999), FilmOps.at(p, 3999))
        assertEquals(FilmSpot(1, 0), FilmOps.at(p, 4000))
        assertEquals(FilmSpot(1, 1000), FilmOps.at(p, 6000))
        assertEquals(FilmSpot(2, 10_000), FilmOps.at(p, 99_999))
        assertEquals(6000, FilmOps.timeOf(p, 1, 1000))
        assertEquals(4000, FilmOps.timeOf(p, 0, 9000))
        assertNull(FilmOps.at(FilmProject(), 0))
    }

    @Test
    fun `cat dau cuoi khong lot ra ngoai clip va khong ngan qua muc`() {
        val p = film(clip("a"))
        assertEquals(1000L to 4000L, FilmOps.trim(p, "a", 1000, 4000).clips[0].let { it.inMs to it.outMs })
        assertEquals(0L to 10_000L, FilmOps.trim(p, "a", -9, 99_999).clips[0].let { it.inMs to it.outMs })
        // Kéo đầu vượt qua cuối: đầu dừng lại trước cuối 0,3 giây, cuối đứng yên.
        val q = FilmOps.trim(p, "a", 1000, 4000)
        assertEquals(3700L to 4000L, FilmOps.trim(q, "a", 9000, 4000).clips[0].let { it.inMs to it.outMs })
        // Kéo cuối vượt qua đầu: cuối dừng lại sau đầu 0,3 giây.
        assertEquals(1000L to 1300L, FilmOps.trim(q, "a", 1000, 200).clips[0].let { it.inMs to it.outMs })
        assertSame(p, FilmOps.trim(p, "khong-co", 1, 2))
        // Clip gốc ngắn hơn mức tối thiểu vẫn dùng được trọn vẹn.
        assertEquals(0L to 200L, FilmOps.trim(film(clip("n", 200)), "n", 150, 160).clips[0].let { it.inMs to it.outMs })
    }

    @Test
    fun `tach clip dang o dau phat`() {
        val p = film(clip("a").copy(inMs = 1000, outMs = 5000, speed = 2f), clip("b"))
        val s = FilmOps.split(p, 1500, "a2")!!
        assertEquals(listOf("a", "a2", "b"), s.clips.map { it.id })
        assertEquals(1000L to 4000L, s.clips[0].let { it.inMs to it.outMs })
        assertEquals(4000L to 5000L, s.clips[1].let { it.inMs to it.outMs })
        assertEquals(p.totalMs, s.totalMs)
        assertNull(FilmOps.split(p, 100, "x"))
        assertNull(FilmOps.split(p, 1950, "x"))
        val full = FilmProject(clips = List(FilmRules.MAX_CLIPS) { clip("c$it") })
        assertNull(FilmOps.split(full, 5000, "x"))
        assertSame(full, FilmOps.add(full, listOf(clip("moi"))))
    }

    @Test
    fun `them xoa doi cho`() {
        val p = FilmOps.add(film(clip("a")), listOf(clip("b"), clip("a"), clip("c")))
        assertEquals(listOf("a", "b", "c"), p.clips.map { it.id })
        assertEquals(listOf("b", "a", "c"), FilmOps.move(p, "a", 1).clips.map { it.id })
        assertEquals(listOf("c", "a", "b"), FilmOps.move(p, "c", -9).clips.map { it.id })
        assertSame(p, FilmOps.move(p, "a", -1))
        assertEquals(listOf("a", "c"), FilmOps.remove(p, "b").clips.map { it.id })
        assertSame(p, FilmOps.remove(p, "z"))
    }

    @Test
    fun `phat nhanh thi noi doan qua ngan, va bo tieng`() {
        val p = film(clip("a").copy(inMs = 9700, outMs = 10_000))
        val c = FilmOps.setSpeed(p, "a", 2f).clips[0]
        assertEquals(9400L to 10_000L, c.inMs to c.outMs)
        assertEquals(300, c.playMs)
        assertFalse(c.audible)
        assertTrue(clip("b").audible)
        assertFalse(clip("b").copy(muted = true).audible)
    }

    @Test
    fun `gioi han va cau bao`() {
        assertEquals("Thêm ít nhất một clip", FilmRules.problem(FilmProject()))
        assertNull(FilmRules.problem(film(clip("a"))))
        val long = film(clip("a", 200_000), clip("b", 200_000))
        assertTrue(FilmRules.problem(long)!!.startsWith("Phim dài 6:40, tối đa 5:00"))
        assertNull(FilmRules.spaceProblem(1_000_000_000, 60_000))
        assertNotNull(FilmRules.spaceProblem(200_000_000, 60_000))
        assertEquals("1:05", FilmRules.clock(64_600))
        assertTrue(FilmRules.dropsFrames(clip("a", fps = 50f)))
        assertTrue(FilmRules.dropsFrames(clip("a", fps = null)))
        assertFalse(FilmRules.dropsFrames(clip("a", fps = 29.97f)))
        assertFalse(FilmRules.dropsFrames(clip("a", fps = 119.88f).copy(speed = 0.25f)))
        assertNotNull(FilmRules.slowNote(clip("a").copy(speed = 0.5f)))
        assertNull(FilmRules.slowNote(clip("a", fps = 100f).copy(speed = 0.25f)))
        assertNull(FilmRules.slowNote(clip("a")))
    }

    @Test
    fun `dat clip ngang vao khung doc`() {
        val f = FilmFrame.TALL
        val fill = FilmPlacement.place(3840, 2160, f.w, f.h, FilmFit.FILL, focusX = 1f)
        assertEquals(PxRect(0, 0, 1080, 1920), fill.dst)
        assertEquals(1f, fill.src.x1, 1e-4f)
        assertEquals(0.3164f, fill.src.x1 - fill.src.x0, 1e-3f)
        assertNull(fill.backdrop)
        val blur = FilmPlacement.place(3840, 2160, f.w, f.h, FilmFit.BLUR)
        assertEquals(PxRect(0, 656, 1080, 608), blur.dst)
        assertEquals(UnitRect(0f, 0f, 1f, 1f), blur.src)
        assertNotNull(blur.backdrop)
        // Clip dọc sẵn: không cần nền mờ. Clip dọc vào khung ngang: hai bên mờ.
        assertNull(FilmPlacement.place(1080, 1920, f.w, f.h, FilmFit.BLUR).backdrop)
        assertEquals(PxRect(656, 0, 608, 1080), FilmPlacement.place(1080, 1920, 1920, 1080, FilmFit.BLUR).dst)
        val top = FilmPlacement.place(1080, 1920, 1920, 1080, FilmFit.FILL, focusY = 0f).src
        assertEquals(0f, top.y0, 0f)
        assertEquals(0.3164f, top.y1, 1e-3f)
        assertEquals(true, FilmPlacement.slidesSideways(1920, 1080, f))
        assertEquals(false, FilmPlacement.slidesSideways(1080, 1920, FilmFrame.WIDE))
        assertNull(FilmPlacement.slidesSideways(1080, 1920, f))
    }

    @Test
    fun `combo anh dung cho video giu mau va lam dep da, bo bop mat va muc can lam mo`() {
        val look = EditLayer(
            lutId = LutRef.Use("l1"),
            values = mapOf(
                Adjust.EXPOSURE to 10f, Adjust.GRAIN to 20f, Adjust.CLARITY to 30f, Adjust.BLOOM to 5f,
                Adjust.DEHAZE to 40f, Adjust.VIGNETTE to 15f, Adjust.SKIN_SMOOTH to 30f, Adjust.FACE_SLIM to 25f,
            ),
        )
        val p = FilmLook.params(look)
        assertEquals("l1", p.lutId)
        assertEquals(setOf(Adjust.EXPOSURE, Adjust.GRAIN, Adjust.VIGNETTE, Adjust.SKIN_SMOOTH), p.values.keys)
        assertEquals(setOf(Adjust.CLARITY, Adjust.BLOOM, Adjust.DEHAZE, Adjust.FACE_SLIM), FilmLook.dropped(look).toSet())
        assertTrue(FilmLook.note(look)!!.startsWith("Video không dùng được: "))
        assertNull(FilmLook.note(EditLayer(values = mapOf(Adjust.CLARITY to 0f, Adjust.DEHAZE to -20f))))
        assertEquals(-20f, FilmLook.params(EditLayer(values = mapOf(Adjust.DEHAZE to -20f)))[Adjust.DEHAZE], 0f)
    }

    @Test
    fun `nhac ngan phat lai cho du phim`() {
        assertEquals(
            listOf(MusicPass(4000, 6000, 0), MusicPass(0, 10_000, 6000), MusicPass(0, 4000, 16_000)),
            FilmSound.passes(10_000, 4000, 20_000),
        )
        assertEquals(listOf(MusicPass(0, 5000, 0)), FilmSound.passes(10_000, 0, 5000))
        assertEquals(9000, FilmSound.passes(10_000, 99_999, 5000)[0].startMs)
        assertTrue(FilmSound.passes(500, 0, 5000).isEmpty())
        assertEquals(0f, FilmSound.musicGain(0.0, 20_000, true, 0.5f), 0f)
        assertEquals(0.5f, FilmSound.musicGain(0.0, 20_000, false, 0.5f), 0f)
        assertEquals(0.25f, FilmSound.musicGain(19_000.0, 20_000, true, 0.5f), 1e-4f)
        assertEquals(0f, FilmSound.musicGain(25_000.0, 20_000, true, 0.5f), 0f)
    }

    @Test
    fun `chinh do to cua PCM`() {
        val input = ByteBuffer.allocate(8).order(ByteOrder.nativeOrder())
        shortArrayOf(1000, -1000, 30_000, -30_000).forEach { input.putShort(it) }
        input.flip()
        val out = ByteBuffer.allocate(8)
        FilmSound.applyGain(input, out, 2, 5) { if (it == 5L) 0.5f else 2f }
        out.flip()
        assertEquals(listOf<Short>(500, -500, 32_767, -32_768), List(4) { out.getShort() })
        assertEquals(0, input.remaining())
    }

    @Test
    fun `tieng PCM cua may anh Sony doi dung thu tu byte`() {
        fun run(kind: PcmKind, vararg bytes: Int): List<Short> {
            val out = ByteBuffer.allocate(16)
            kind.to16(ByteBuffer.wrap(ByteArray(bytes.size) { bytes[it].toByte() }), out)
            out.flip()
            return List(out.remaining() / 2) { out.getShort() }
        }
        assertEquals(listOf<Short>(0x1234, -2), run(PcmKind.S16BE, 0x12, 0x34, 0xFF, 0xFE, 0x55))
        assertEquals(listOf<Short>(0x1234, -2), run(PcmKind.S16LE, 0x34, 0x12, 0xFE, 0xFF))
        assertEquals(listOf<Short>(0x1234), run(PcmKind.S24BE, 0x12, 0x34, 0x56))
        assertEquals(listOf<Short>(0x1234), run(PcmKind.S24LE, 0x56, 0x34, 0x12))
        assertEquals(listOf<Short>(0x1234), run(PcmKind.S32BE, 0x12, 0x34, 0x56, 0x78))
        assertEquals(listOf<Short>(0x1234), run(PcmKind.S32LE, 0x78, 0x56, 0x34, 0x12))
        assertEquals(listOf<Short>(0, -32_768), run(PcmKind.U8, 128, 0))
        assertEquals(listOf<Short>(-32_767), run(PcmKind.F32LE, 0, 0, 0x80, 0xBF))
    }

    @Test
    fun `luu va mo lai phim`() {
        val dir = createTempDirectory().toFile()
        try {
            val store = FilmStore(dir)
            assertEquals(FilmProject(), store.load())
            val song = File(dir, "bai.mp3").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val name = store.adoptMusic(song, 1)
            val p = film(clip("a").copy(inMs = 500, focusX = 0.2f)).copy(
                look = EditLayer(lutId = LutRef.Use("l"), values = mapOf(Adjust.EXPOSURE to 5f)),
                frame = FilmFrame.WIDE, fit = FilmFit.BLUR, music = FilmMusic(file = name, name = "Bài", fileMs = 3), withLogo = true,
            )
            store.save(p)
            assertEquals(p, store.load())
            assertContentEquals(byteArrayOf(1, 2, 3), store.musicFile(p.music)!!.readBytes())
            val second = store.adoptMusic(song, 2)
            assertNotNull(store.musicFile(p.music)) // hoàn tác vẫn quay về được bài cũ
            store.sweep(p.copy(music = FilmMusic(file = second)))
            assertNull(store.musicFile(p.music))
            assertNotNull(store.musicFile(FilmMusic(file = second)))
            // Tên tệp lạ không được dẫn ra ngoài thư mục phim.
            assertNull(store.musicFile(FilmMusic(file = "../bai.mp3")))
            File(store.dir, "project.json").writeText("hỏng")
            assertEquals(FilmProject(), store.load())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `clip cu khong co truong moi van doc duoc`() {
        val c = EditJson.decodeFromString(
            FilmClip.serializer(),
            """{"id":"a","uri":"u","name":"n","durationMs":900,"width":10,"height":20,"hasAudio":false}""",
        )
        assertEquals(900, c.outMs)
        assertEquals(1f, c.speed, 0f)
    }
}
