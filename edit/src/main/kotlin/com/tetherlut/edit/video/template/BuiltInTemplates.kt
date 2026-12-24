package com.tetherlut.edit.video.template

import com.tetherlut.edit.music.Songs
import com.tetherlut.edit.video.Transition
import com.tetherlut.edit.video.template.SlotMotion.PAN_DOWN
import com.tetherlut.edit.video.template.SlotMotion.PAN_LEFT
import com.tetherlut.edit.video.template.SlotMotion.PAN_RIGHT
import com.tetherlut.edit.video.template.SlotMotion.PAN_UP
import com.tetherlut.edit.video.template.SlotMotion.STILL
import com.tetherlut.edit.video.template.SlotMotion.ZOOM_IN
import com.tetherlut.edit.video.template.SlotMotion.ZOOM_OUT
import com.tetherlut.edit.video.template.TextPos.BOTTOM
import com.tetherlut.edit.video.template.TextPos.TOP
import com.tetherlut.edit.video.template.TextSize.LARGE
import com.tetherlut.edit.video.template.TextSize.MEDIUM
import kotlin.math.roundToInt

/**
 * Mẫu dựng sẵn: khung và nhạc đều do app tự vẽ, tự tạo (không kèm file). Độ dài mỗi ô tính bằng số phách của bài nhạc.
 * Chữ không đặt giữa khung vì chỗ đó thường là mặt người.
 */
object BuiltInTemplates {
    private class Text(val slot: Int, val text: String, val pos: TextPos, val size: TextSize)

    private fun template(
        id: String,
        name: String,
        group: TemplateGroup,
        track: String,
        beats: List<Int>,
        motions: List<SlotMotion>,
        transition: Transition,
        transitionMs: Int,
        frame: FrameStyle = FrameStyle.NONE,
        font: TextFont = TextFont.SANS,
        anim: TextAnim = TextAnim.FADE,
        texts: List<Text> = emptyList(),
    ): VideoTemplate {
        val period = checkNotNull(Songs.byId(track)).grid.periodMs
        var total = 0
        val slots = beats.mapIndexed { i, n ->
            // Làm tròn theo mốc dồn để ảnh cuối vẫn đúng phách.
            val from = (total * period).roundToInt()
            total += n
            val t = texts.firstOrNull { it.slot == i }
            TemplateSlot(
                durationMs = (total * period).roundToInt() - from,
                motion = motions[i % motions.size],
                text = t?.text.orEmpty(),
                textPos = t?.pos ?: BOTTOM,
                textSize = t?.size ?: MEDIUM,
                textAnim = anim,
            )
        }
        return VideoTemplate(
            id = VideoTemplate.BUILT_IN_PREFIX + id, name = name, slots = slots, transition = transition, transitionMs = transitionMs,
            frameStyle = frame, font = font, track = track, group = group,
        )
    }

    private fun even(slots: Int, beats: Int) = List(slots) { beats }

    val all: List<VideoTemplate> = listOf(
        template(
            "cuoi", "Cưới nhẹ nhàng", TemplateGroup.SOFT, "nang-som", even(8, 4),
            listOf(ZOOM_IN, PAN_RIGHT, ZOOM_OUT, PAN_LEFT), Transition.CROSSFADE, 900,
            font = TextFont.SERIF,
            texts = listOf(Text(0, "Our Wedding Day", BOTTOM, LARGE), Text(7, "Thank you", BOTTOM, MEDIUM)),
        ),
        template(
            "cuoivang", "Cưới viền vàng", TemplateGroup.EVENT, "nang-som", even(8, 4),
            listOf(ZOOM_OUT, ZOOM_IN, PAN_UP), Transition.CROSSFADE, 1000,
            frame = FrameStyle.GOLD, font = TextFont.SERIF, anim = TextAnim.RISE,
            texts = listOf(Text(0, "Save the Date", BOTTOM, LARGE), Text(3, "Mãi bên nhau", BOTTOM, MEDIUM), Text(7, "Trân trọng cảm ơn", BOTTOM, MEDIUM)),
        ),
        template(
            "pho", "Phố chậm", TemplateGroup.SOFT, "pho-dem", even(8, 4),
            listOf(PAN_RIGHT, PAN_LEFT, PAN_UP, ZOOM_OUT), Transition.DIP_BLACK, 700,
        ),
        template(
            "polaroid", "Nhật ký Polaroid", TemplateGroup.SOFT, "chuyen-di", even(10, 4),
            listOf(ZOOM_IN, ZOOM_OUT), Transition.SLIDE_LEFT, 450,
            frame = FrameStyle.POLAROID, font = TextFont.SERIF, anim = TextAnim.WIPE,
            texts = listOf(Text(0, "Một ngày thật vui", BOTTOM, MEDIUM), Text(4, "Cười lên nào!", BOTTOM, MEDIUM), Text(9, "Hẹn gặp lại", BOTTOM, MEDIUM)),
        ),
        template(
            "cuonphim", "Cuộn phim", TemplateGroup.SOFT, "thanh-xuan", listOf(4, 4, 2, 2, 4, 4, 2, 2, 4, 4),
            listOf(PAN_UP, PAN_DOWN, ZOOM_IN), Transition.SLIDE_UP, 500,
            frame = FrameStyle.FILM, font = TextFont.MONO, anim = TextAnim.WIPE,
            texts = listOf(Text(0, "Thước phim của chúng mình", BOTTOM, MEDIUM)),
        ),
        template(
            "tapchi", "Tạp chí", TemplateGroup.SOFT, "thanh-xuan", even(8, 4),
            listOf(ZOOM_IN, PAN_LEFT, ZOOM_OUT, PAN_RIGHT), Transition.CROSSFADE, 500,
            frame = FrameStyle.WHITE, font = TextFont.SERIF, anim = TextAnim.RISE,
            texts = listOf(Text(0, "Street Portrait", TOP, LARGE), Text(4, "Khoảnh khắc", BOTTOM, MEDIUM)),
        ),
        template(
            "dulich", "Du lịch sôi động", TemplateGroup.LIVELY, "chuyen-di", listOf(4, 2, 2, 4, 2, 2, 4, 2, 2, 4, 2, 2),
            listOf(ZOOM_IN, PAN_LEFT, PAN_UP, ZOOM_OUT, PAN_RIGHT), Transition.SLIDE_LEFT, 350,
            anim = TextAnim.POP, texts = listOf(Text(0, "Travel Diary", TOP, LARGE)),
        ),
        template(
            "nhipnhanh", "Nhịp nhanh", TemplateGroup.LIVELY, "bat-nhip", even(16, 2),
            listOf(STILL, ZOOM_IN), Transition.CUT, 0,
        ),
        template(
            "chopnhip", "Chớp nhịp", TemplateGroup.LIVELY, "bat-nhip", listOf(4, 2, 2, 4, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2),
            listOf(ZOOM_IN, ZOOM_OUT), Transition.FLASH, 420,
            font = TextFont.CONDENSED, anim = TextAnim.POP, texts = listOf(Text(0, "LET'S GO", BOTTOM, LARGE)),
        ),
        template(
            "thoitrang", "Thời trang", TemplateGroup.LIVELY, "bat-nhip", listOf(4, 2, 2, 2, 2, 4, 2, 2, 2, 2, 4, 4),
            listOf(ZOOM_IN, PAN_UP, ZOOM_OUT, PAN_DOWN), Transition.ZOOM, 260,
            font = TextFont.CONDENSED, anim = TextAnim.RISE,
            texts = listOf(Text(0, "NEW LOOK", BOTTOM, LARGE), Text(5, "STREET STYLE", BOTTOM, LARGE), Text(11, "FOLLOW ME", BOTTOM, LARGE)),
        ),
        template(
            "vhs", "Băng VHS", TemplateGroup.LIVELY, "pho-dem", listOf(4, 2, 2, 4, 2, 2, 4, 4, 4),
            listOf(ZOOM_IN, STILL, PAN_RIGHT), Transition.CUT, 0,
            frame = FrameStyle.VHS, font = TextFont.MONO, anim = TextAnim.WIPE,
            texts = listOf(Text(0, "Ngày ấy", BOTTOM, LARGE)),
        ),
        template(
            "dienanh", "Điện ảnh", TemplateGroup.SOFT, "man-bac", even(8, 4),
            listOf(PAN_RIGHT, ZOOM_IN, PAN_LEFT, ZOOM_OUT), Transition.DIP_BLACK, 800,
            frame = FrameStyle.CINEMA, font = TextFont.SERIF, anim = TextAnim.FADE,
            texts = listOf(Text(0, "Một câu chuyện nhỏ", BOTTOM, LARGE), Text(7, "The End", BOTTOM, LARGE)),
        ),
        template(
            "kyyeu", "Kỷ yếu", TemplateGroup.EVENT, "thanh-xuan", even(10, 4),
            listOf(ZOOM_IN, ZOOM_OUT, PAN_DOWN), Transition.ZOOM, 500,
            anim = TextAnim.RISE,
            texts = listOf(Text(0, "Thanh xuân của chúng ta", BOTTOM, LARGE), Text(9, "Hẹn ngày gặp lại", BOTTOM, MEDIUM)),
        ),
        template(
            "tet", "Tết sum vầy", TemplateGroup.EVENT, "tet-ve", listOf(4, 4, 2, 2, 4, 2, 2, 4, 4, 4),
            listOf(ZOOM_IN, PAN_LEFT, ZOOM_OUT, PAN_RIGHT), Transition.SLIDE_LEFT, 400,
            frame = FrameStyle.TET, font = TextFont.SERIF, anim = TextAnim.POP,
            texts = listOf(Text(0, "Chúc mừng năm mới", BOTTOM, LARGE), Text(9, "An khang thịnh vượng", BOTTOM, MEDIUM)),
        ),
        template(
            "noel", "Giáng sinh", TemplateGroup.EVENT, "giang-sinh", listOf(4, 4, 4, 2, 2, 4, 4, 4, 4),
            listOf(ZOOM_IN, ZOOM_OUT), Transition.CROSSFADE, 600,
            frame = FrameStyle.NOEL, font = TextFont.SERIF, anim = TextAnim.FADE,
            texts = listOf(Text(0, "Merry Christmas", BOTTOM, LARGE), Text(8, "Giáng sinh an lành", BOTTOM, MEDIUM)),
        ),
        template(
            "sinhnhat", "Sinh nhật", TemplateGroup.EVENT, "chuyen-di", listOf(4, 2, 2, 4, 2, 2, 4, 2, 2, 4, 4),
            listOf(ZOOM_IN, PAN_UP, ZOOM_OUT), Transition.ZOOM, 350,
            frame = FrameStyle.PARTY, anim = TextAnim.POP,
            texts = listOf(Text(0, "Happy Birthday!", BOTTOM, LARGE), Text(10, "Thổi nến nào", BOTTOM, MEDIUM)),
        ),
    )

    fun byId(id: String): VideoTemplate? = all.firstOrNull { it.id == id }
}
