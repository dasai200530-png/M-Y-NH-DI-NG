package com.tetherlut.edit.video.template

import com.tetherlut.edit.video.Transition
import com.tetherlut.edit.video.template.SlotMotion.PAN_DOWN
import com.tetherlut.edit.video.template.SlotMotion.PAN_LEFT
import com.tetherlut.edit.video.template.SlotMotion.PAN_RIGHT
import com.tetherlut.edit.video.template.SlotMotion.PAN_UP
import com.tetherlut.edit.video.template.SlotMotion.STILL
import com.tetherlut.edit.video.template.SlotMotion.ZOOM_IN
import com.tetherlut.edit.video.template.SlotMotion.ZOOM_OUT

/** Vài mẫu dựng sẵn, không kèm nhạc hay file nào (nhạc do người dùng chọn). */
object BuiltInTemplates {
    private fun slots(n: Int, ms: Int, motions: List<SlotMotion>): List<TemplateSlot> =
        List(n) { TemplateSlot(durationMs = ms, motion = motions[it % motions.size]) }

    private fun List<TemplateSlot>.withText(i: Int, text: String, pos: TextPos, size: TextSize): List<TemplateSlot> =
        mapIndexed { k, s -> if (k == i) s.copy(text = text, textPos = pos, textSize = size) else s }

    val all: List<VideoTemplate> = listOf(
        VideoTemplate(
            id = "${VideoTemplate.BUILT_IN_PREFIX}cuoi",
            name = "Cưới nhẹ nhàng",
            slots = slots(8, 3000, listOf(ZOOM_IN, PAN_RIGHT, ZOOM_OUT, PAN_LEFT))
                .withText(0, "Our Wedding Day", TextPos.CENTER, TextSize.LARGE)
                .withText(7, "Thank you", TextPos.BOTTOM, TextSize.MEDIUM),
            transition = Transition.CROSSFADE,
            transitionMs = 900,
        ),
        VideoTemplate(
            id = "${VideoTemplate.BUILT_IN_PREFIX}dulich",
            name = "Du lịch sôi động",
            slots = slots(12, 1500, listOf(ZOOM_IN, PAN_LEFT, PAN_UP, ZOOM_OUT, PAN_RIGHT))
                .withText(0, "Travel Diary", TextPos.TOP, TextSize.LARGE),
            transition = Transition.SLIDE_LEFT,
            transitionMs = 350,
        ),
        VideoTemplate(
            id = "${VideoTemplate.BUILT_IN_PREFIX}kyyeu",
            name = "Kỷ yếu",
            slots = slots(10, 2500, listOf(ZOOM_IN, ZOOM_OUT, PAN_DOWN))
                .withText(0, "Thanh xuân của chúng ta", TextPos.BOTTOM, TextSize.LARGE),
            transition = Transition.ZOOM,
            transitionMs = 500,
        ),
        VideoTemplate(
            id = "${VideoTemplate.BUILT_IN_PREFIX}pho",
            name = "Phố chậm",
            slots = slots(8, 2800, listOf(PAN_RIGHT, PAN_LEFT, PAN_UP, ZOOM_OUT)),
            transition = Transition.DIP_BLACK,
            transitionMs = 700,
        ),
        VideoTemplate(
            id = "${VideoTemplate.BUILT_IN_PREFIX}nhipnhanh",
            name = "Nhịp nhanh",
            slots = slots(16, 900, listOf(STILL, ZOOM_IN)),
            transition = Transition.CUT,
            transitionMs = 0,
        ),
    )

    fun byId(id: String): VideoTemplate? = all.firstOrNull { it.id == id }
}
