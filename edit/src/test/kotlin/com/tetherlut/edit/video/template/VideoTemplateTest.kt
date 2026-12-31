package com.tetherlut.edit.video.template

import com.tetherlut.edit.video.FitMode
import com.tetherlut.edit.video.NormRect
import com.tetherlut.edit.video.Transition
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VideoTemplateTest {
    private fun tpl(vararg ms: Int, transition: Transition = Transition.CROSSFADE, trMs: Int = 600) = VideoTemplate(
        id = "t1", name = "Thử", slots = ms.map { TemplateSlot(durationMs = it) }, transition = transition, transitionMs = trMs,
    )

    @Test
    fun planUsesFirstSlotsOrFirstPhotos() {
        val t = tpl(1000, 2000, 3000)
        val few = TemplateRules.plan(t, 2)
        assertEquals(2, few.slots.size)
        assertEquals(3000, few.photoMs)
        assertNotNull(few.notice)
        val many = TemplateRules.plan(t, 5)
        assertEquals(3, many.slots.size)
        assertTrue(many.notice!!.contains("3 ảnh đầu"))
        assertNull(TemplateRules.plan(t, 3).notice)
        assertNotNull(TemplateRules.problem(TemplateRules.plan(t, 0)))
    }

    @Test
    fun timelineFollowsSlotDurationsAndTransitions() {
        val t = tpl(1000, 2000, 3000, trMs = 500)
        val plan = TemplateRules.plan(t, 3)
        val tl = TemplateRules.timeline(t, plan, List(3) { FitMode.COVER })
        assertEquals(6000, tl.totalMs)
        assertEquals(listOf(0.0, 1000.0, 3000.0), tl.items.map { it.startMs })
        // Chuyển cảnh vào ô 2 bị giới hạn 40% của 2000 = 800 → giữ 500; ô 1 kết thúc khi ô 2 vào xong.
        assertEquals(1500.0, tl.items[0].endMs, 1e-9)
        assertEquals(3500.0, tl.items[1].endMs, 1e-9)
        assertEquals(6000.0, tl.items[2].endMs, 1e-9)
        val mid = tl.frameAt(1250.0)
        assertEquals(2, mid.layers.size)
    }

    @Test
    fun cutHasNoOverlap() {
        val t = tpl(900, 900, 900, transition = Transition.CUT, trMs = 300)
        val tl = TemplateRules.timeline(t, TemplateRules.plan(t, 3), List(3) { FitMode.COVER })
        assertEquals(900.0, tl.items[0].endMs, 1e-9)
        assertEquals(1, tl.frameAt(950.0).layers.size)
        assertEquals(1, tl.frameAt(950.0).layers[0].item)
    }

    @Test
    fun slideLeftAndZoomMoveLayers() {
        val t = tpl(2000, 2000, transition = Transition.SLIDE_LEFT, trMs = 400)
        val tl = TemplateRules.timeline(t, TemplateRules.plan(t, 2), List(2) { FitMode.COVER })
        val f = tl.frameAt(2200.0)
        assertEquals(2, f.layers.size)
        assertTrue(f.layers[0].dest.left < 0f)
        assertTrue(f.layers[1].dest.left > 0f && f.layers[1].dest.left < 1f)
        val z = tpl(2000, 2000, transition = Transition.ZOOM, trMs = 400)
        val zl = TemplateRules.timeline(z, TemplateRules.plan(z, 2), List(2) { FitMode.COVER })
        val zf = zl.frameAt(2100.0)
        val d: NormRect = zf.layers[1].dest
        assertTrue(d.left < 0f && d.right > 1f)
    }

    @Test
    fun introAndOutroFramesAreCutsWithoutDecoration() {
        val t = tpl(2000, 2000)
        val plan = TemplateRules.plan(t, 2)
        val tl = TemplateRules.timeline(t, plan, List(2) { FitMode.COVER }, introFrames = 30, outroFrames = 15)
        assertEquals(30 + 2 + 15, tl.items.size)
        assertEquals(1000 + 4000 + 500, tl.totalMs)
        // Mỗi khung intro đúng 1 khung video.
        for (k in 0 until 30) {
            val f = tl.frameAt(tl.timeMsOf(k))
            assertEquals(k, f.layers.single().item)
            assertEquals(0f, f.logoAlpha)
        }
        val photo = tl.frameAt(2000.0)
        assertEquals(30, photo.layers.single().item)
        assertTrue(photo.logoAlpha > 0f)
        assertEquals(31, tl.frameAt(tl.totalMs - 600.0).layers.last().item)
        assertEquals(46, tl.frameAt(tl.totalMs - 10.0).layers.single().item)
    }

    @Test
    fun clipFramesCapped() {
        assertEquals(60, TemplateRules.clipFrames(2000))
        assertEquals(150, TemplateRules.clipFrames(12_000))
    }

    @Test
    fun normalizeClampsAndDropsBadNames() {
        val bad = VideoTemplate(
            id = "x", name = "   ", transitionMs = 99_999, music = "../a.mp3", frame = "khung.jpg", intro = "intro.mp4",
            slots = listOf(TemplateSlot(durationMs = 10, text = "a\nb", overlay = "o/x.png"), TemplateSlot(durationMs = 99_999, overlay = "ok.png")),
        )
        val n = TemplateRules.normalize(bad)
        assertEquals("Mẫu không tên", n.name)
        assertEquals(TemplateRules.MAX_TRANSITION_MS, n.transitionMs)
        assertNull(n.music)
        assertNull(n.frame)
        assertEquals("intro.mp4", n.intro)
        assertEquals(TemplateRules.MIN_SLOT_MS, n.slots[0].durationMs)
        assertEquals("a b", n.slots[0].text)
        assertNull(n.slots[0].overlay)
        assertEquals(TemplateRules.MAX_SLOT_MS, n.slots[1].durationMs)
        assertEquals("ok.png", n.slots[1].overlay)
        assertFalse(TemplateRules.assetNameOk(".hidden.png"))
        assertFalse(TemplateRules.assetNameOk("a.exe"))
    }

    @Test
    fun jsonRoundTripAndBuiltIns() {
        val t = tpl(1000, 1500).copy(music = "nhac.mp3", musicName = "Bài hát")
        assertEquals(TemplateRules.normalize(t), TemplateRules.decode(TemplateRules.encode(t)))
        assertNull(TemplateRules.decode("{nope"))
        assertTrue(BuiltInTemplates.all.size >= 4)
        for (b in BuiltInTemplates.all) {
            assertTrue(b.builtIn)
            assertEquals(b, TemplateRules.normalize(b))
            assertNull(TemplateRules.problem(TemplateRules.plan(b, b.slots.size)))
        }
        assertFalse(TemplateRules.copyOf(BuiltInTemplates.all[0], "moi").builtIn)
    }

    private fun zipOf(entries: Map<String, ByteArray>): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z ->
            for ((k, v) in entries) {
                z.putNextEntry(ZipEntry(k))
                z.write(v)
                z.closeEntry()
            }
        }
        return bos.toByteArray()
    }

    @Test
    fun zipRoundTrip() {
        val src = Files.createTempDirectory("tpl").toFile()
        File(src, "khung.png").writeBytes(byteArrayOf(1, 2, 3))
        File(src, "nhac.mp3").writeBytes(byteArrayOf(4, 5))
        val t = tpl(1000).copy(frame = "khung.png", music = "nhac.mp3", intro = "mat.mp4")
        val bos = ByteArrayOutputStream()
        TemplateZip.write(src, t, bos)
        val dest = Files.createTempDirectory("tpl2").toFile()
        val back = TemplateZip.read(ByteArrayInputStream(bos.toByteArray()), dest, "moi")
        assertEquals("moi", back.id)
        assertEquals("khung.png", back.frame)
        assertEquals("nhac.mp3", back.music)
        assertNull(back.intro) // file thiếu thì gỡ tham chiếu
        assertEquals(listOf(1, 2, 3), File(dest, "khung.png").readBytes().map { it.toInt() })
    }

    @Test
    fun zipRejectsTraversalAndExtras() {
        val json = TemplateRules.encode(tpl(1000).copy(frame = "k.png")).toByteArray()
        val bytes = zipOf(
            mapOf(
                "template.json" to json,
                "../evil.png" to byteArrayOf(9),
                "k.png" to byteArrayOf(7),
                "thua.png" to byteArrayOf(8),
                "x.sh" to byteArrayOf(1),
            ),
        )
        val parent = Files.createTempDirectory("tpl3").toFile()
        val dest = File(parent, "d").apply { mkdirs() }
        val t = TemplateZip.read(ByteArrayInputStream(bytes), dest, "id2")
        assertEquals("k.png", t.frame)
        assertFalse(File(parent, "evil.png").exists())
        assertEquals(setOf("k.png"), dest.list()!!.toSet())
        assertFailsWith<TemplateZipError> {
            TemplateZip.read(ByteArrayInputStream(zipOf(mapOf("k.png" to byteArrayOf(1)))), File(parent, "e").apply { mkdirs() }, "id3")
        }
    }
}
