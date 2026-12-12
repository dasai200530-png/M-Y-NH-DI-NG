package com.tetherlut.app.render

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.lut.LutEntry
import com.tetherlut.edit.render.RenderKey
import com.tetherlut.edit.PatchRef
import com.tetherlut.edit.PushStroke
import com.tetherlut.edit.RestoreDot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RenderKeysTest {
    private val luts = listOf(LutEntry("warm", "Ấm áp", "builtin", contentHash = "h1"))

    @Test
    fun `chi chinh mau thi khoa nhu ke hoach 2 va khong doc phan tich`() {
        val p = EditParams("warm", mapOf(Adjust.EXPOSURE to 10f))
        var asked = 0
        val key = RenderKeys.of(p, luts) { asked++; "v1-abc" }
        assertEquals(RenderKey.of(p, "h1"), key)
        assertEquals(0, asked)
    }

    @Test
    fun `khoa logo noi cuoi chuoi, khong co thi giu nguyen`() {
        val p = EditParams("warm", mapOf(Adjust.EXPOSURE to 10f))
        val plain = RenderKeys.of(p, luts) { null }
        assertEquals(plain, RenderKeys.of(p, luts, null) { null })
        val withLogo = RenderKeys.of(p, luts, logoKey = "logo=x") { null }
        assertEquals("$plain;logo=x", withLogo)
        assertTrue(withLogo.endsWith(";logo=x"))
    }

    @Test
    fun `co lam dep thi khoa gom khoa phan tich`() {
        val p = EditParams(null, mapOf(Adjust.SKIN_SMOOTH to 40f))
        val withAnalysis = RenderKeys.of(p, luts) { "v1-abc" }
        assertEquals(RenderKey.of(p, null, "v1-abc"), withAnalysis)
        assertTrue(withAnalysis.endsWith(";analysis=v1-abc"))
        assertNotEquals(withAnalysis, RenderKeys.of(p, luts) { null })
    }

    @Test
    fun `hasBeauty dem dang, keo chan, la ao, nguoi, net day va khoi phuc, khong dem manh va diem chan`() {
        assertTrue(RenderKeys.hasBeauty(EditParams(null, mapOf(Adjust.LEG_LENGTHEN to 10f))))
        assertTrue(RenderKeys.hasBeauty(EditParams(null, mapOf(Adjust.CLOTHES_SMOOTH to 10f))))
        assertTrue(RenderKeys.hasBeauty(EditParams(null, mapOf(Adjust.BODY_SLIM to 10f))))
        assertTrue(RenderKeys.hasBeauty(EditParams(null, emptyMap(), people = mapOf(0 to mapOf(Adjust.ARM_SLIM to 5f)))))
        assertTrue(RenderKeys.hasBeauty(EditParams(null, emptyMap(), pushes = listOf(PushStroke(0.5f, 0.5f, 0.1f, 0.01f, 0f)))))
        assertTrue(RenderKeys.hasBeauty(EditParams(null, emptyMap(), restores = listOf(RestoreDot(0.5f, 0.5f, 0.05f)))))
        assertFalse(RenderKeys.hasBeauty(EditParams(null, emptyMap(), legStart = 0.6f)))
        assertFalse(RenderKeys.hasBeauty(EditParams(null, emptyMap(), patches = listOf(PatchRef("a", 0f, 0f, 0.1f, 0.1f)))))
    }

    @Test
    fun `khoa doi khi manh va doi, diem chan, nguoi doi`() {
        val a = EditParams(null, emptyMap(), patches = listOf(PatchRef("a", 0f, 0f, 0.1f, 0.1f)))
        val b = a.copy(patches = a.patches + PatchRef("b", 0.2f, 0.2f, 0.1f, 0.1f))
        assertNotEquals(RenderKeys.of(a, luts) { null }, RenderKeys.of(b, luts) { null })
        assertNotEquals(RenderKeys.of(a, luts) { null }, RenderKeys.of(EditParams.DEFAULT, luts) { null })
        val leg = EditParams(null, mapOf(Adjust.LEG_LENGTHEN to 20f))
        assertNotEquals(RenderKeys.of(leg, luts) { "v2-x" }, RenderKeys.of(leg.copy(legStart = 0.5f), luts) { "v2-x" })
        // Khóa phân tích đổi (v1 -> v2) thì khóa render đổi: ảnh thu nhỏ dựng lại.
        assertNotEquals(RenderKeys.of(leg, luts) { "v1-x" }, RenderKeys.of(leg, luts) { "v2-x" })
    }

    @Test
    fun `chi co hat thi khong doc phan tich va khoa nhu truoc`() {
        val p = EditParams(null, mapOf(Adjust.GRAIN to 50f))
        var asked = 0
        val key = RenderKeys.of(p, luts) { asked++; "v1-abc" }
        assertEquals(RenderKey.of(p, null), key)
        assertEquals(0, asked)
    }

    @Test
    fun `xoa phong doc khoa phan tich nhu lam dep`() {
        val p = EditParams(null, mapOf(Adjust.BG_BLUR to 30f))
        var asked = 0
        val key = RenderKeys.of(p, luts) { asked++; "v1-abc" }
        assertEquals(1, asked)
        assertTrue(key.endsWith(";analysis=v1-abc"))
        assertEquals(RenderKey.of(p, null, "v1-abc"), key)
        assertNotEquals(key, RenderKeys.of(p, luts) { "v2-abc" })
    }

    @Test
    fun `khoa phan tich ghi sau khi luu giu lai khi mat na nguoi van duoc dung`() {
        assertEquals("k", RenderKeys.savedAnalysisKey(false, false, "k"))
        assertEquals("k", RenderKeys.savedAnalysisKey(false, true, "k"))
        assertEquals(null, RenderKeys.savedAnalysisKey(true, false, "k"))
        assertEquals("k", RenderKeys.savedAnalysisKey(true, true, "k"))
    }

    @Test
    fun `lut khong con trong thu vien thi hash null`() {
        val p = EditParams("gone", emptyMap())
        assertEquals(RenderKey.of(p, null), RenderKeys.of(p, luts) { null })
    }
}
