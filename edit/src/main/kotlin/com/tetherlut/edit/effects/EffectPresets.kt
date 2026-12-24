package com.tetherlut.edit.effects

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditLayer

/** Một nhóm hiệu ứng dựng sẵn: tên hiển thị và giá trị các thanh (thanh không có trong [values] = mặc định). */
data class EffectPreset(val nameVi: String, val values: Map<Adjust, Float>)

object EffectPresets {
    val all: List<EffectPreset> = listOf(
        EffectPreset("Không", emptyMap()),
        EffectPreset(
            "Film",
            mapOf(Adjust.GRAIN to 35f, Adjust.VIGNETTE to 20f, Adjust.HALATION to 25f, Adjust.SPLIT_AMOUNT to 25f),
        ),
        EffectPreset(
            "Mơ màng",
            mapOf(Adjust.BLOOM to 45f, Adjust.LIGHT_LEAK to 30f, Adjust.VIGNETTE to -15f, Adjust.GRAIN to 10f),
        ),
        EffectPreset(
            "Điện ảnh",
            mapOf(
                Adjust.SPLIT_AMOUNT to 45f, Adjust.SPLIT_SHADOW_HUE to 190f, Adjust.SPLIT_HIGHLIGHT_HUE to 35f,
                Adjust.VIGNETTE to 35f, Adjust.GRAIN to 15f,
            ),
        ),
        EffectPreset(
            "Đen trắng cổ điển",
            mapOf(Adjust.BW to 100f, Adjust.BW_TONE to 30f, Adjust.GRAIN to 30f, Adjust.VIGNETTE to 25f),
        ),
    )

    /** Mục hiệu ứng mà nhóm sẵn không đụng tới: xóa phông, rõ nét, khử mờ là lựa chọn riêng của từng ảnh. */
    val independent: Set<Adjust> = setOf(Adjust.BG_BLUR, Adjust.CLARITY, Adjust.DEHAZE)

    /** Bỏ mọi mục hiệu ứng của [layer] trừ [independent], rồi đặt giá trị của nhóm. */
    fun apply(layer: EditLayer, preset: EffectPreset): EditLayer {
        var out = layer
        for (a in Adjust.effects) if (a !in independent) out = out.without(a)
        for ((a, v) in preset.values) out = out.with(a, v)
        return out
    }
}
