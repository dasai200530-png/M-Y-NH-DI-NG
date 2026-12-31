package com.tetherlut.edit.render

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.PatchRef
import com.tetherlut.edit.PushStroke
import com.tetherlut.edit.RestoreDot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse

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
    fun faceBeautyKeyIsStableAndCarriesTheAlgorithmVersion() {
        val p = EditParams(
            "x",
            mapOf(Adjust.SKIN_SMOOTH to 30f, Adjust.FACE_SLIM to 10f),
            mapOf(1 to mapOf(Adjust.FACE_SLIM to 25f), 0 to mapOf(Adjust.CHIN_V to 40f)),
        )
        assertEquals(
            "lut=h;FACE_SLIM=10.0;SKIN_SMOOTH=30.0;face0.CHIN_V=40.0;face1.FACE_SLIM=25.0;algo=2;analysis=a1",
            RenderKey.of(p, "h", "a1"),
        )
    }

    @Test
    fun newFieldsChangeKey() {
        val base = EditParams("x", emptyMap())
        val keys = listOf(
            base,
            base.copy(values = mapOf(Adjust.BODY_SLIM to 40f)),
            base.copy(people = mapOf(1 to mapOf(Adjust.WAIST_SLIM to 30f))),
            base.copy(legStart = 0.55f),
            base.copy(pushes = listOf(PushStroke(1f, 2f, 0.1f, 0.01f, -0.02f))),
            base.copy(restores = listOf(RestoreDot(1f, 2f, 0.1f))),
            base.copy(patches = listOf(PatchRef("p1", 0.1f, 0.2f, 0.3f, 0.4f))),
        ).map { RenderKey.of(it, "h", "a1") }
        assertEquals(keys.size, keys.toSet().size, keys.toString())
        assertEquals("lut=h;BODY_SLIM=40.0;algo=2;analysis=a1", keys[1])
    }

    @Test
    fun pushesAndRestoresCountAsBeautyForTheAnalysisKey() {
        val base = EditParams("x", emptyMap())
        assertTrue(RenderKey.of(base.copy(pushes = listOf(PushStroke(1f, 2f, 0.1f, 0.01f, -0.02f))), "h", "a1").endsWith(";analysis=a1"))
        assertTrue(RenderKey.of(base.copy(restores = listOf(RestoreDot(1f, 2f, 0.1f))), "h", "a1").endsWith(";analysis=a1"))
        assertFalse(";analysis=" in RenderKey.of(base.copy(patches = listOf(PatchRef("p1", 0.1f, 0.2f, 0.3f, 0.4f))), "h", "a1"))
        assertFalse(";analysis=" in RenderKey.of(base, "h", "a1"))
    }

    @Test
    fun peopleOrderDoesNotMatter() {
        val a = EditParams("x", emptyMap(), people = linkedMapOf(0 to mapOf(Adjust.ARM_SLIM to 5f), 1 to mapOf(Adjust.BODY_SLIM to 9f)))
        val b = EditParams("x", emptyMap(), people = linkedMapOf(1 to mapOf(Adjust.BODY_SLIM to 9f), 0 to mapOf(Adjust.ARM_SLIM to 5f)))
        assertEquals(RenderKey.of(a, "h", "a"), RenderKey.of(b, "h", "a"))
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
    fun effectKeysAndAnalysisOnlyForBgBlur() {
        val base = EditParams("x", emptyMap())
        val grain = base.copy(values = mapOf(Adjust.GRAIN to 30f))
        assertEquals("lut=h;GRAIN=30.0", RenderKey.of(grain, "h", "a1"))
        val blur = base.copy(values = mapOf(Adjust.BG_BLUR to 30f))
        assertEquals("lut=h;BG_BLUR=30.0;algo=2;analysis=a1", RenderKey.of(blur, "h", "a1"))
        assertEquals("lut=h;BG_BLUR=30.0", RenderKey.of(blur, "h", null))
        assertNotEquals(RenderKey.of(base, "h"), RenderKey.of(grain, "h"))
        assertNotEquals(
            RenderKey.of(base.copy(values = mapOf(Adjust.SPLIT_SHADOW_HUE to 100f)), "h"),
            RenderKey.of(base, "h"),
        )
    }

    @Test
    fun defaultEntriesIgnored() {
        val a = EditParams("x", mapOf(Adjust.EXPOSURE to 10f))
        val b = EditParams("x", mapOf(Adjust.EXPOSURE to 10f, Adjust.TINT to 0f, Adjust.LUT_STRENGTH to 100f))
        assertEquals(RenderKey.of(a, "h"), RenderKey.of(b, "h"))
    }
}
