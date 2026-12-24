package com.tetherlut.edit.video.template

import com.tetherlut.edit.music.BeatGrid
import com.tetherlut.edit.music.Songs
import com.tetherlut.edit.video.FitMode
import com.tetherlut.edit.video.NormRect
import com.tetherlut.edit.video.Transition
import com.tetherlut.edit.video.VideoTimeline
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Khung, chữ động, chớp sáng và cắt theo nhịp. */
class TemplateMotionTest {
    private fun timeline(t: VideoTemplate, intro: Int = 0): VideoTimeline {
        val plan = TemplateRules.plan(t, t.slots.size)
        return TemplateRules.timeline(t, plan, List(plan.slots.size) { FitMode.COVER }, intro)
    }

    private fun captioned(anim: TextAnim, frame: FrameStyle = FrameStyle.NONE) = VideoTemplate(
        id = "t", name = "Thử", frameStyle = frame, transition = Transition.CROSSFADE, transitionMs = 400,
        slots = listOf(TemplateSlot(2000), TemplateSlot(3000, text = "Chào", textAnim = anim), TemplateSlot(2000)),
    )

    @Test
    fun captionComesInAfterThePhotoAndLeavesBeforeTheNext() {
        for (anim in TextAnim.entries) {
            val tl = timeline(captioned(anim))
            assertTrue(tl.frameAt(1900.0).texts.isEmpty(), "$anim hiện sớm")
            assertTrue(tl.frameAt(2150.0).texts.isEmpty(), "$anim hiện khi ảnh chưa vào")
            val rest = tl.frameAt(3500.0).texts.single()
            assertEquals(1, rest.item)
            assertEquals(1f, rest.alpha, 1e-3f)
            assertEquals(NormRect(0f, 0f, 1f, 1f), rest.dest, "$anim phải về đúng chỗ")
            assertEquals(rest.crop, rest.dest)
            assertTrue(tl.frameAt(4900.0).texts.single().alpha < 0.6f, "$anim chưa mờ đi")
            assertTrue(tl.frameAt(5010.0).texts.isEmpty(), "$anim còn dính sang ảnh sau")
        }
    }

    @Test
    fun eachAnimationMovesItsOwnWay() {
        val at = 2350.0
        assertEquals(1f, timeline(captioned(TextAnim.NONE)).frameAt(at).texts.single().alpha)
        assertTrue(timeline(captioned(TextAnim.FADE)).frameAt(at).texts.single().alpha in 0.1f..0.95f)
        val rise = timeline(captioned(TextAnim.RISE)).frameAt(at).texts.single()
        assertTrue(rise.dest.top > 0.002f && rise.dest.left == 0f)
        val pop = timeline(captioned(TextAnim.POP))
        val sizes = (0..60).map { pop.frameAt(2210.0 + it * 10).texts.single().dest.let { d -> d.right - d.left } }
        assertTrue(sizes.first() < 0.8f && sizes.max() > 1.01f && sizes.max() < 1.15f, "nảy quá cỡ rồi về: $sizes")
        val wipe = timeline(captioned(TextAnim.WIPE)).frameAt(at).texts.single()
        assertEquals(wipe.crop, wipe.dest)
        assertTrue(wipe.crop.right in 0.1f..0.99f)
    }

    @Test
    fun lastCaptionStaysUntilTheVideoFades() {
        val t = VideoTemplate(id = "t", name = "x", slots = listOf(TemplateSlot(2000), TemplateSlot(3000, text = "Hết", textAnim = TextAnim.FADE)))
        assertEquals(1f, timeline(t).frameAt(4100.0).texts.single().alpha, 1e-3f)
        assertTrue(timeline(t).frameAt(4900.0).texts.single().alpha < 0.2f)
    }

    @Test
    fun flashIsBrightOnlyAtTheCut() {
        val t = VideoTemplate(id = "t", name = "x", transition = Transition.FLASH, transitionMs = 400, slots = List(3) { TemplateSlot(1000) })
        val tl = timeline(t)
        assertEquals(1f, tl.frameAt(900.0).layers.single().gain)
        val cut = tl.frameAt(1001.0).layers.single()
        assertEquals(1, cut.item)
        assertTrue(cut.gain > 3f)
        assertEquals(1f, tl.frameAt(1500.0).layers.single().gain)
    }

    @Test
    fun polaroidPutsThePhotoInsideItsWindowWithoutStretching() {
        for (style in FrameStyle.entries) {
            val w = style.window
            assertEquals(w.right - w.left, w.bottom - w.top, 1e-5f, "$style làm méo ảnh")
        }
        val tl = timeline(captioned(TextAnim.FADE, FrameStyle.POLAROID), intro = 30)
        assertEquals(FrameStyle.POLAROID.window, tl.frameAt(1000.0 + 1000).layers.single().dest)
        // Intro không có khung thì vẫn đầy màn hình.
        assertEquals(NormRect(0f, 0f, 1f, 1f), tl.frameAt(500.0).layers.single().dest)
        // Chữ nằm ở phần giấy trắng dưới ảnh.
        assertTrue(TemplateRules.captionY(TextPos.BOTTOM, FrameStyle.POLAROID) > FrameStyle.POLAROID.window.bottom)
    }

    @Test
    fun onBeatMakesEveryCutLandOnABeat() {
        val grid = BeatGrid(60_000.0 / 97.3)
        for (t in BuiltInTemplates.all) {
            val s = TemplateRules.onBeat(t, grid)
            var end = 0
            for ((a, b) in t.slots.zip(s.slots)) {
                assertTrue(b.durationMs in TemplateRules.MIN_SLOT_MS..TemplateRules.MAX_SLOT_MS)
                assertTrue(abs(a.durationMs - b.durationMs) < 0.55 * grid.periodMs + 2, "${t.id} đổi quá nhiều")
                end += b.durationMs
                val beats = end / grid.periodMs
                assertEquals(0.0, (beats - beats.roundToInt()) * grid.periodMs, 1.0)
            }
        }
        // Nhịp quá dày thì ô phải ôm đủ số phách để không ngắn hơn mức cho phép.
        val fast = TemplateRules.onBeat(VideoTemplate("t", "x", List(4) { TemplateSlot(500) }), BeatGrid(330.0))
        assertTrue(fast.slots.all { it.durationMs >= TemplateRules.MIN_SLOT_MS })
    }

    @Test
    fun builtInsAreCutToTheirOwnMusic() {
        assertTrue(BuiltInTemplates.all.size >= 15)
        assertEquals(BuiltInTemplates.all.size, BuiltInTemplates.all.map { it.id }.toSet().size)
        assertEquals(BuiltInTemplates.all.size, BuiltInTemplates.all.map { it.name }.toSet().size)
        for (t in BuiltInTemplates.all) {
            val song = assertNotNull(Songs.byId(t.track), t.id)
            var end = 0
            for (s in t.slots) {
                end += s.durationMs
                val beats = end / song.grid.periodMs
                assertEquals(0.0, (beats - beats.roundToInt()) * song.grid.periodMs, 1.0, t.id)
            }
            assertTrue(end in 15_000..30_000, "${t.id} dài $end ms")
        }
        // Mỗi khung vẽ sẵn đều có mẫu dùng tới.
        assertEquals(FrameStyle.entries.toSet(), BuiltInTemplates.all.map { it.frameStyle }.toSet())
    }

    @Test
    fun newFieldsSurviveJsonAndOldFilesStillOpen() {
        val t = TemplateRules.copyOf(checkNotNull(BuiltInTemplates.byId("builtin-tet")), "ban-sao")
        assertEquals(t, TemplateRules.decode(TemplateRules.encode(t)))
        val old = """{"id":"cu","name":"Mẫu cũ","slots":[{"durationMs":2000,"text":"Hi"}]}"""
        val o = assertNotNull(TemplateRules.decode(old))
        assertEquals(FrameStyle.NONE, o.frameStyle)
        assertEquals(TextAnim.NONE, o.slots[0].textAnim)
        // Gói từ bản app mới hơn: giá trị lạ thì về mặc định chứ không hỏng cả mẫu.
        val newer = """{"id":"moi","name":"M","frameStyle":"KHUNG_LA","track":"bai-la","slots":[{"textAnim":"XOAY"}]}"""
        val n = assertNotNull(TemplateRules.decode(newer))
        assertEquals(FrameStyle.NONE, n.frameStyle)
        assertNull(n.track)
    }

    @Test
    fun textsCanBeReplacedWithoutTouchingTheTemplate() {
        val t = checkNotNull(BuiltInTemplates.byId("builtin-cuoi"))
        val s = TemplateRules.withTexts(t, mapOf(0 to "  Lan & Huy ", 7 to ""))
        assertEquals("Lan & Huy", s.slots[0].text)
        assertEquals("", s.slots[7].text)
        assertEquals("Our Wedding Day", t.slots[0].text)
    }
}
