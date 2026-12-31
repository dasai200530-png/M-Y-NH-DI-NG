package com.tetherlut.app.ui.editor

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.beauty.PersonMask
import com.tetherlut.edit.effects.EffectPreset
import com.tetherlut.edit.effects.EffectPresets
import kotlin.math.abs

/** Một nhóm thanh của tab Hiệu ứng. */
data class EffectSection(val titleVi: String, val items: List<Adjust>)

/** Logic thuần của tab Hiệu ứng (test được không cần Android). */
object EffectsLogic {
    const val NO_PERSON_HINT = "Không nhận ra người trong ảnh – không xóa phông được"

    /** Mặt nạ người có ít nhất phần này số ô là người (≥ 128/255) thì coi là có người; dưới đó là nhiễu. */
    private const val MIN_PERSON_FRACTION = 0.02

    /** Bốn nhóm thanh, đủ 13 mục hiệu ứng, mỗi mục một lần. */
    val sections: List<EffectSection> = listOf(
        EffectSection(
            "Màu phim",
            listOf(Adjust.BW, Adjust.BW_TONE, Adjust.SPLIT_AMOUNT, Adjust.SPLIT_SHADOW_HUE, Adjust.SPLIT_HIGHLIGHT_HUE),
        ),
        EffectSection("Ánh sáng", listOf(Adjust.BLOOM, Adjust.HALATION, Adjust.LIGHT_LEAK, Adjust.VIGNETTE)),
        EffectSection("Chi tiết", listOf(Adjust.CLARITY, Adjust.DEHAZE, Adjust.GRAIN)),
        EffectSection("Xóa phông", listOf(Adjust.BG_BLUR)),
    )

    /**
     * Gợi ý dưới thanh Xóa phông: [hasPerson] null = phân tích chưa xong (chưa nói gì); false = phân tích xong mà
     * không có người (hoặc phân tích lỗi) nên xóa phông bị bỏ qua. Thanh bằng 0 thì không gợi ý.
     */
    fun bgBlurHint(p: EditParams, hasPerson: Boolean?): String? =
        if (p[Adjust.BG_BLUR] != 0f && hasPerson == false) NO_PERSON_HINT else null

    /**
     * Nhóm sẵn đang khớp với thông số [p] (mọi mục hiệu ứng trừ Xóa phông bằng giá trị của nhóm, mục không có trong
     * nhóm bằng mặc định); null khi không nhóm nào khớp.
     */
    fun activePreset(p: EditParams): EffectPreset? = EffectPresets.all.firstOrNull { preset ->
        Adjust.effects.all { a -> a in EffectPresets.independent || p[a] == (preset.values[a] ?: a.default) }
    }

    /** Mặt nạ có người thật (không chỉ vài ô nhiễu). */
    fun hasPerson(mask: PersonMask): Boolean {
        var n = 0
        for (b in mask.values) if ((b.toInt() and 0xFF) >= 128) n++
        return n >= maxOf(1.0, mask.values.size * MIN_PERSON_FRACTION)
    }

    /** `hue(h)` của công thức tách tông: rgb 0..1 của màu độ [h]. */
    fun hueRgb(h: Float): FloatArray {
        fun ch(offset: Float): Float {
            val x = (h / 60f + offset).mod(6f)
            return (abs(x - 3f) - 1f).coerceIn(0f, 1f)
        }
        return floatArrayOf(ch(0f), ch(4f), ch(2f))
    }

    /** Ô màu cạnh nhãn của hai thanh màu tách tông; các thanh khác không có (null). */
    fun hueSwatch(a: Adjust, value: Float): FloatArray? =
        if (a == Adjust.SPLIT_SHADOW_HUE || a == Adjust.SPLIT_HIGHLIGHT_HUE) hueRgb(value) else null
}
