package com.tetherlut.app.ui.editor

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.beauty.PersonMask
import com.tetherlut.edit.effects.EffectPresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectsLogicTest {
    private fun p(vararg v: Pair<Adjust, Float>) = EditParams(null, mapOf(*v))

    @Test
    fun `goi y xoa phong ba truong hop`() {
        val on = p(Adjust.BG_BLUR to 40f)
        // Chưa phân tích xong: chưa nói gì.
        assertNull(EffectsLogic.bgBlurHint(on, null))
        // Phân tích xong mà không có người: gợi ý.
        assertEquals(
            "Không nhận ra người trong ảnh – không xóa phông được",
            EffectsLogic.bgBlurHint(on, false),
        )
        // Có người: không gợi ý.
        assertNull(EffectsLogic.bgBlurHint(on, true))
        // Thanh xóa phông bằng 0: không bao giờ gợi ý.
        assertNull(EffectsLogic.bgBlurHint(EditParams.DEFAULT, false))
    }

    @Test
    fun `cac nhom thanh phu dung 11 muc moi muc mot lan`() {
        assertEquals(
            listOf("Màu phim", "Ánh sáng", "Chi tiết", "Xóa phông"),
            EffectsLogic.sections.map { it.titleVi },
        )
        assertEquals(
            listOf(Adjust.BW, Adjust.BW_TONE, Adjust.SPLIT_AMOUNT, Adjust.SPLIT_SHADOW_HUE, Adjust.SPLIT_HIGHLIGHT_HUE),
            EffectsLogic.sections[0].items,
        )
        assertEquals(
            listOf(Adjust.BLOOM, Adjust.HALATION, Adjust.LIGHT_LEAK, Adjust.VIGNETTE),
            EffectsLogic.sections[1].items,
        )
        assertEquals(listOf(Adjust.CLARITY, Adjust.DEHAZE, Adjust.GRAIN), EffectsLogic.sections[2].items)
        assertEquals(listOf(Adjust.BG_BLUR), EffectsLogic.sections[3].items)
        val all = EffectsLogic.sections.flatMap { it.items }
        assertEquals(13, all.size)
        assertEquals(Adjust.effects.toSet(), all.toSet())
        assertEquals(all.size, all.toSet().size)
    }

    @Test
    fun `mau o thanh tach tong chi co o hai thanh mau`() {
        assertNotNull(EffectsLogic.hueSwatch(Adjust.SPLIT_SHADOW_HUE, 210f))
        assertNotNull(EffectsLogic.hueSwatch(Adjust.SPLIT_HIGHLIGHT_HUE, 40f))
        assertNull(EffectsLogic.hueSwatch(Adjust.SPLIT_AMOUNT, 40f))
        // hue(0) = đỏ, hue(120) = lục, hue(240) = lam (công thức của kế hoạch).
        assertEquals(floatArrayOf(1f, 0f, 0f).toList(), EffectsLogic.hueRgb(0f).toList())
        assertEquals(floatArrayOf(0f, 1f, 0f).toList(), EffectsLogic.hueRgb(120f).toList())
        assertEquals(floatArrayOf(0f, 0f, 1f).toList(), EffectsLogic.hueRgb(240f).toList())
    }

    @Test
    fun `nhom san dang chon khop sau khi ap, bo qua xoa phong`() {
        val film = EffectPresets.all.first { it.nameVi == "Film" }
        val applied = film.values.entries.fold(EditParams.DEFAULT) { acc, (a, v) -> acc.copy(values = acc.values + (a to v)) }
        assertEquals(film, EffectsLogic.activePreset(applied))
        assertEquals(film, EffectsLogic.activePreset(applied.copy(values = applied.values + (Adjust.BG_BLUR to 60f))))
        assertEquals(EffectPresets.all.first { it.nameVi == "Không" }, EffectsLogic.activePreset(EditParams.DEFAULT))
        assertNull(EffectsLogic.activePreset(p(Adjust.GRAIN to 77f)))
    }

    @Test
    fun `co nguoi khi du diem anh cua mat na la nguoi`() {
        val none = PersonMask(10, 10, ByteArray(100))
        assertFalse(EffectsLogic.hasPerson(none))
        val few = PersonMask(10, 10, ByteArray(100).also { it[5] = 255.toByte() }) // 1% = nhiễu
        assertFalse(EffectsLogic.hasPerson(few))
        val some = PersonMask(10, 10, ByteArray(100) { if (it < 10) 255.toByte() else 0 })
        assertTrue(EffectsLogic.hasPerson(some))
    }
}
