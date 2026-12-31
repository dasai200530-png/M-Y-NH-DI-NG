package com.tetherlut.app.render

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.lut.LutEntry
import com.tetherlut.edit.render.RenderKey
import org.junit.Assert.assertEquals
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
    fun `co lam dep thi khoa gom khoa phan tich`() {
        val p = EditParams(null, mapOf(Adjust.SKIN_SMOOTH to 40f))
        val withAnalysis = RenderKeys.of(p, luts) { "v1-abc" }
        assertEquals(RenderKey.of(p, null, "v1-abc"), withAnalysis)
        assertTrue(withAnalysis.endsWith(";analysis=v1-abc"))
        assertNotEquals(withAnalysis, RenderKeys.of(p, luts) { null })
    }

    @Test
    fun `lut khong con trong thu vien thi hash null`() {
        val p = EditParams("gone", emptyMap())
        assertEquals(RenderKey.of(p, null), RenderKeys.of(p, luts) { null })
    }
}
