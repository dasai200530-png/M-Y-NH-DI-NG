package com.tetherlut.app.ui.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoUiLogicTest {
    @Test fun disabledReasons() {
        assertEquals("Chọn ít nhất 3 ảnh", VideoUiLogic.createDisabledReason(2, false, false))
        assertEquals("Đang dựng một video khác", VideoUiLogic.createDisabledReason(5, true, true))
        assertEquals("Đang đọc file nhạc…", VideoUiLogic.createDisabledReason(5, false, true))
        assertNull(VideoUiLogic.createDisabledReason(5, false, false))
        assertEquals("Đang kiểm tra dựng video", VideoUiLogic.createDisabledReason(5, false, false, true))
    }

    @Test fun toggleKeepsOrder() {
        assertEquals(listOf("b") to null, VideoUiLogic.toggle(listOf("a", "b"), "a"))
        assertEquals(listOf("a", "b", "c") to null, VideoUiLogic.toggle(listOf("a", "b"), "c"))
    }

    @Test fun toggleCapsAt20() {
        val keys = (1..20).map { "p:$it" }
        assertEquals(keys to "Chọn tối đa 20 ảnh", VideoUiLogic.toggle(keys, "x"))
    }

    @Test fun timeLabel() {
        assertEquals("1:05", VideoUiLogic.timeLabel(65_000))
        assertEquals("0:00", VideoUiLogic.timeLabel(0))
    }

    @Test fun maxMusicStart() {
        assertEquals(0L, VideoUiLogic.maxMusicStartMs(3_000))
        assertEquals(175_000L, VideoUiLogic.maxMusicStartMs(180_000))
    }

    @Test fun logoSwitch() {
        assertEquals(false to false, VideoUiLogic.logoSwitch(false, true))
        assertEquals(true to false, VideoUiLogic.logoSwitch(true, false))
        assertEquals(true to true, VideoUiLogic.logoSwitch(true, true))
    }

    private fun builtIn(id: String) = checkNotNull(com.tetherlut.edit.video.template.BuiltInTemplates.byId("builtin-$id"))

    @Test fun songFollowsTheTemplateUntilAnotherIsPicked() {
        val t = builtIn("tet")
        assertEquals("tet-ve", VideoUiLogic.song(MusicPick.FromTemplate, t)?.id)
        assertEquals("pho-dem", VideoUiLogic.song(MusicPick.Track("pho-dem"), t)?.id)
        assertEquals("pho-dem", VideoUiLogic.song(MusicPick.Track("pho-dem"), null)?.id)
        assertNull(VideoUiLogic.song(MusicPick.Silent, t))
        assertNull(VideoUiLogic.song(MusicPick.Own, t))
        assertNull(VideoUiLogic.song(MusicPick.FromTemplate, null))
        // Mẫu có file nhạc riêng thì bài có sẵn nhường chỗ.
        assertNull(VideoUiLogic.song(MusicPick.FromTemplate, t.copy(music = "a.mp3")))
    }

    @Test fun beatComesFromWhateverMusicWillPlay() {
        val t = builtIn("nhipnhanh")
        val heard = com.tetherlut.edit.music.BeatGrid(480.0, 120.0)
        val found = BeatState.Found(heard)
        assertEquals(heard, VideoUiLogic.beat(true, MusicPick.Own, t, found))
        assertNull(VideoUiLogic.beat(true, MusicPick.Own, t, BeatState.Unclear))
        assertNull(VideoUiLogic.beat(false, MusicPick.Own, t, found))
        assertNull(VideoUiLogic.beat(true, MusicPick.Silent, t, found))
        assertNull(VideoUiLogic.beat(true, MusicPick.Own, null, found))
        assertEquals(78.0, VideoUiLogic.beat(true, MusicPick.Track("pho-dem"), t, found)!!.bpm, 1e-6)
    }

    @Test fun preparedTemplateHasNewWordsAndLandsOnBeats() {
        val t = builtIn("tet")
        val p = VideoUiLogic.prepare(t, mapOf(0 to "Nhà Lan 2027"), com.tetherlut.edit.music.BeatGrid(500.0))
        assertEquals("Nhà Lan 2027", p.slots[0].text)
        assertEquals(t.slots[9].text, p.slots[9].text)
        assertEquals(emptyList<Int>(), p.slots.map { it.durationMs % 500 }.filter { it != 0 })
        assertEquals(t, VideoUiLogic.prepare(t, emptyMap(), null))
        // Nhạc đi kèm mẫu thì cắt theo nhịp không làm đổi gì.
        assertEquals(t.slots, VideoUiLogic.prepare(t, emptyMap(), VideoUiLogic.beat(true, MusicPick.FromTemplate, t, BeatState.Idle)).slots)
    }

    @Test fun createWaitsForTheBeat() {
        assertEquals("Đang dò nhịp của bài…", VideoUiLogic.createDisabledReason(5, false, false, false, builtIn("tet"), findingBeat = true))
    }

    @Test fun templateHelpers() {
        val t = com.tetherlut.edit.video.template.BuiltInTemplates.all.first()
        assertNull(VideoUiLogic.createDisabledReason(1, false, false, false, t))
        assertEquals("Chọn ít nhất 1 ảnh", VideoUiLogic.createDisabledReason(0, false, false, false, t))
        // Hai ô, mỗi ô 4 phách ở 72 BPM.
        assertEquals(6667, VideoUiLogic.templateEstimateMs(t, 2))
        assertEquals(11667, VideoUiLogic.templateEstimateMs(t.copy(intro = "a.mp4"), 2))
        assertEquals("2,5", VideoUiLogic.seconds(2500))
        assertEquals("3", VideoUiLogic.seconds(3000))
        assertEquals("mau-video-cuoi-nhe-nhang.zip", VideoUiLogic.zipName("Cưới nhẹ nhàng"))
        assertEquals("mau-video-tetherlut.zip", VideoUiLogic.zipName("!!!"))
    }
}
