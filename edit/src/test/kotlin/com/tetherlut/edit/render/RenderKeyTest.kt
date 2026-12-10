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
    fun defaultEntriesIgnored() {
        val a = EditParams("x", mapOf(Adjust.EXPOSURE to 10f))
        val b = EditParams("x", mapOf(Adjust.EXPOSURE to 10f, Adjust.TINT to 0f, Adjust.LUT_STRENGTH to 100f))
        assertEquals(RenderKey.of(a, "h"), RenderKey.of(b, "h"))
    }
}
