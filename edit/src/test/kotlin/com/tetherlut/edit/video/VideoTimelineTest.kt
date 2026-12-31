package com.tetherlut.edit.video

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class VideoTimelineTest {
    private fun cover(n: Int) = List(n) { FitMode.COVER }
    private val full = NormRect(0f, 0f, 1f, 1f)

    @Test
    fun itemSpans() {
        val t = VideoTimeline(15_000, VideoStyle.NHE_NHANG, cover(3))
        assertEquals(listOf(0.0, 5000.0, 10000.0), t.items.map { it.startMs })
        assertEquals(listOf(5800.0, 10800.0, 15000.0), t.items.map { it.endMs })
        val t20 = VideoTimeline(30_000, VideoStyle.NHE_NHANG, cover(20))
        assertEquals(7500.0, t20.items[5].startMs, 1e-9)
        assertEquals(9600.0, t20.items[5].endMs, 1e-9)
    }

    @Test
    fun frameTiming() {
        val t = VideoTimeline(15_000, VideoStyle.NHE_NHANG, cover(3))
        assertEquals(450, t.frameCount)
        assertEquals(33_333L, t.ptsUs(1))
        assertEquals(1_000_000L, t.ptsUs(30))
        assertEquals(14_966_666L, t.ptsUs(449))
        for (k in 1 until t.frameCount) assertTrue(t.ptsUs(k) > t.ptsUs(k - 1))
    }

    @Test
    fun crossfadeFrames() {
        val t = VideoTimeline(15_000, VideoStyle.NHE_NHANG, cover(3))
        val a = t.frameAt(2500.0)
        assertEquals(1, a.layers.size)
        assertEquals(0, a.layers[0].item)
        assertEquals(1f, a.layers[0].alpha, 1e-6f)
        assertEquals(full, a.layers[0].dest)
        assertEquals(1f, a.logoAlpha, 1e-6f)
        val b = t.frameAt(5400.0)
        assertEquals(listOf(0, 1), b.layers.map { it.item })
        assertEquals(1f, b.layers[0].alpha, 1e-5f)
        assertEquals(0.5f, b.layers[1].alpha, 1e-5f)
        assertEquals(0f, t.frameAt(0.0).logoAlpha, 1e-6f)
        assertEquals(0.5f, t.frameAt(200.0).logoAlpha, 1e-5f)
        assertEquals(0.5f, t.frameAt(14600.0).logoAlpha, 1e-5f)
    }

    @Test
    fun dipBlackMidTransitionIsBlack() {
        val t = VideoTimeline(15_000, VideoStyle.DIEN_ANH, cover(3))
        val mid = t.items[1].startMs + 0.5 * 1000.0
        val sum = t.frameAt(mid).layers.sumOf { it.alpha.toDouble() }
        assertEquals(0.0, sum, 1e-5)
    }

    @Test
    fun slideUpMidTransition() {
        val t = VideoTimeline(15_000, VideoStyle.SOI_DONG, cover(3))
        val mid = t.items[1].startMs + 0.5 * 450.0
        val f = t.frameAt(mid)
        assertEquals(2, f.layers.size)
        val o = f.layers[0].dest
        val i = f.layers[1].dest
        assertEquals(NormRect(0f, -0.5f, 1f, 0.5f), NormRect(o.left, o.top, o.right, o.bottom))
        assertEquals(0f, o.left, 1e-5f); assertEquals(-0.5f, o.top, 1e-5f)
        assertEquals(0.5f, o.bottom, 1e-5f)
        assertEquals(0.5f, i.top, 1e-5f); assertEquals(1.5f, i.bottom, 1e-5f)
        assertEquals(1f, f.layers[0].alpha, 1e-5f)
        assertEquals(1f, f.layers[1].alpha, 1e-5f)
    }

    @Test
    fun liveItems() {
        val t = VideoTimeline(15_000, VideoStyle.NHE_NHANG, cover(3))
        assertEquals(0..1, t.liveItems(5400.0))
        assertEquals(0..0, t.liveItems(2500.0))
    }

    @Test
    fun sweepAllStylesAndModes() {
        for (style in VideoStyle.values()) for (n in listOf(3, 10, 20)) for (total in listOf(15_000, 30_000)) {
            val modes = List(n) { if (it % 2 == 0) FitMode.COVER else FitMode.FIT_BLUR }
            val t = VideoTimeline(total, style, modes)
            for (k in 0 until t.frameCount) {
                val f = t.frameAt(t.timeMsOf(k))
                assertTrue(f.layers.size <= 2)
                for (l in f.layers) {
                    val c = l.crop
                    assertTrue(c.left >= -1e-5f && c.top >= -1e-5f && c.right <= 1f + 1e-5f && c.bottom <= 1f + 1e-5f)
                    assertEquals(c.right - c.left, c.bottom - c.top, 1e-5f)
                    if (modes[l.item] == FitMode.FIT_BLUR) {
                        assertEquals(0.5f, (c.left + c.right) / 2, 1e-5f)
                        assertEquals(0.5f, (c.top + c.bottom) / 2, 1e-5f)
                    }
                }
            }
            for (it in t.items) {
                // DIP_BLACK draws no incoming layer before the midpoint, so absent is fine there.
                val l = t.frameAt(it.startMs).layers.firstOrNull { l -> l.item == it.index } ?: continue
                assertEquals(KenBurns.crop(it.motion, 0f, it.mode), l.crop)
            }
        }
    }

    @Test
    fun residencyPlans() {
        assertEquals(Residency(listOf(0), emptyList(), 1), ItemResidency.plan(0..0, emptySet(), 5))
        assertEquals(Residency(emptyList(), listOf(0), 2), ItemResidency.plan(1..1, setOf(0, 1), 5))
        val last = ItemResidency.plan(4..4, setOf(3, 4), 5)
        assertEquals(Residency(emptyList(), listOf(3), null), last)
        assertNull(last.prefetch)
    }

    @Test
    fun residencyStaysSmall() {
        val t = VideoTimeline(30_000, VideoStyle.SOI_DONG, cover(20))
        val resident = HashSet<Int>()
        for (k in 0 until t.frameCount) {
            val plan = ItemResidency.plan(t.liveItems(t.timeMsOf(k)), resident, 20)
            resident.removeAll(plan.drop.toSet())
            resident.addAll(plan.upload)
            plan.prefetch?.let { resident.add(it) }
            assertTrue(resident.size <= 3, "frame $k resident=$resident")
        }
    }

    @Test
    fun videoSizeChoice() {
        assertEquals(VideoSize(1080, 1920), VideoSize.choose { _, _ -> true })
        assertEquals(VideoSize(720, 1280), VideoSize.choose { w, h -> w == 720 && h == 1280 })
        assertNull(VideoSize.choose { _, _ -> false })
    }
}
