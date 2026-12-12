package com.tetherlut.edit.effects

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditLayer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EffectPresetsTest {
    private fun preset(name: String) = EffectPresets.all.first { it.nameVi == name }

    @Test
    fun exactlyFivePresetsWithNamesAndValues() {
        assertEquals(listOf("Không", "Film", "Mơ màng", "Điện ảnh", "Đen trắng cổ điển"), EffectPresets.all.map { it.nameVi })
        assertTrue(preset("Không").values.isEmpty())
        assertEquals(
            mapOf(Adjust.GRAIN to 35f, Adjust.VIGNETTE to 20f, Adjust.HALATION to 25f, Adjust.SPLIT_AMOUNT to 25f),
            preset("Film").values,
        )
        assertEquals(
            mapOf(Adjust.BLOOM to 45f, Adjust.LIGHT_LEAK to 30f, Adjust.VIGNETTE to -15f, Adjust.GRAIN to 10f),
            preset("Mơ màng").values,
        )
        assertEquals(
            mapOf(
                Adjust.SPLIT_AMOUNT to 45f, Adjust.SPLIT_SHADOW_HUE to 190f, Adjust.SPLIT_HIGHLIGHT_HUE to 35f,
                Adjust.VIGNETTE to 35f, Adjust.GRAIN to 15f,
            ),
            preset("Điện ảnh").values,
        )
        assertEquals(
            mapOf(Adjust.BW to 100f, Adjust.BW_TONE to 30f, Adjust.GRAIN to 30f, Adjust.VIGNETTE to 25f),
            preset("Đen trắng cổ điển").values,
        )
        EffectPresets.all.forEach { p -> p.values.forEach { (a, v) -> assertTrue(v in a.min..a.max) } }
    }

    @Test
    fun applyKeepsBgBlurAndColorAndClearsOldEffects() {
        val layer = EditLayer().with(Adjust.BG_BLUR, 40f).with(Adjust.BLOOM, 70f).with(Adjust.EXPOSURE, 12f).with(Adjust.GRAIN, 90f)
        val out = EffectPresets.apply(layer, preset("Film"))
        assertEquals(40f, out.values[Adjust.BG_BLUR])
        assertNull(out.values[Adjust.BLOOM])
        assertEquals(12f, out.values[Adjust.EXPOSURE])
        assertEquals(35f, out.values[Adjust.GRAIN])
        assertEquals(25f, out.values[Adjust.HALATION])
    }

    @Test
    fun nonePresetClearsEffectsExceptBgBlur() {
        val layer = EditLayer().with(Adjust.BG_BLUR, 40f).with(Adjust.BW, 100f).with(Adjust.SPLIT_SHADOW_HUE, 100f)
        val out = EffectPresets.apply(layer, preset("Không"))
        assertEquals(mapOf(Adjust.BG_BLUR to 40f), out.values)
    }
}
