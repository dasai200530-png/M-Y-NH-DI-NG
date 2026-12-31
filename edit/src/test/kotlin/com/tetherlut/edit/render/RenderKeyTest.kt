package com.tetherlut.edit.render

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class RenderKeyTest {
    @Test
    fun orderDoesNotMatter() {
        val a = EditParams("x", linkedMapOf(Adjust.EXPOSURE to 10f, Adjust.TINT to 5f))
        val b = EditParams("x", linkedMapOf(Adjust.TINT to 5f, Adjust.EXPOSURE to 10f))
        assertEquals(RenderKey.of(a, "h"), RenderKey.of(b, "h"))
    }

    @Test
    fun changesAlterKey() {
        val a = EditParams("x", mapOf(Adjust.EXPOSURE to 10f))
        val b = EditParams("x", mapOf(Adjust.EXPOSURE to 11f))
        assertNotEquals(RenderKey.of(a, "h"), RenderKey.of(b, "h"))
        assertNotEquals(RenderKey.of(a, "h"), RenderKey.of(a, "h2"))
        assertNotEquals(RenderKey.of(a, "h"), RenderKey.of(a, null))
    }

    @Test
    fun colorOnlyKeyUnchangedFromPlan2() {
        val p = EditParams("x", mapOf(Adjust.EXPOSURE to 25f, Adjust.CONTRAST to -10f, Adjust.SHARPNESS to 40f, Adjust.TINT to 0f))
        assertEquals("lut=h;CONTRAST=-10.0;EXPOSURE=25.0;SHARPNESS=40.0", RenderKey.of(p, "h"))
    }

    @Test
    fun analysisKeyIgnoredWithoutBeauty() {
        val p = EditParams("x", mapOf(Adjust.EXPOSURE to 25f))
        assertEquals(RenderKey.of(p, "h"), RenderKey.of(p, "h", "a1"))
        val zero = EditParams("x", mapOf(Adjust.SKIN_SMOOTH to 0f), mapOf(0 to mapOf(Adjust.CHIN_V to 0f)))
        assertEquals(RenderKey.of(p, "h"), RenderKey.of(zero.copy(values = p.values), "h", "a1"))
    }

    @Test
    fun analysisKeyCountsWithBeauty() {
        val p = EditParams("x", mapOf(Adjust.SKIN_SMOOTH to 30f))
        assertNotEquals(RenderKey.of(p, "h", "a1"), RenderKey.of(p, "h", "a2"))
        assertNotEquals(RenderKey.of(p, "h", "a1"), RenderKey.of(p, "h"))
        val f = EditParams("x", emptyMap(), mapOf(1 to mapOf(Adjust.FACE_SLIM to 20f)))
        assertNotEquals(RenderKey.of(f, "h", "a1"), RenderKey.of(f, "h", "a2"))
    }

    @Test
    fun facesChangeKeyAndOrderDoesNotMatter() {
        val none = EditParams("x", emptyMap())
        val a = EditParams("x", emptyMap(), linkedMapOf(0 to mapOf(Adjust.EYE_ENLARGE to 10f), 1 to mapOf(Adjust.NOSE_SLIM to 5f)))
        val b = EditParams("x", emptyMap(), linkedMapOf(1 to mapOf(Adjust.NOSE_SLIM to 5f), 0 to mapOf(Adjust.EYE_ENLARGE to 10f)))
        assertNotEquals(RenderKey.of(none, "h", "a"), RenderKey.of(a, "h", "a"))
        assertEquals(RenderKey.of(a, "h", "a"), RenderKey.of(b, "h", "a"))
    }

    @Test
    fun defaultEntriesIgnored() {
        val a = EditParams("x", mapOf(Adjust.EXPOSURE to 10f))
        val b = EditParams("x", mapOf(Adjust.EXPOSURE to 10f, Adjust.TINT to 0f, Adjust.LUT_STRENGTH to 100f))
        assertEquals(RenderKey.of(a, "h"), RenderKey.of(b, "h"))
    }
}
