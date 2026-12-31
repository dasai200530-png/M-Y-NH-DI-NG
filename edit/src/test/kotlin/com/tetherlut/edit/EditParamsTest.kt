package com.tetherlut.edit

import kotlinx.serialization.encodeToString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EditParamsTest {
    @Test
    fun resolveWithNoLayersIsDefault() {
        val p = resolve()
        assertEquals(EditParams.DEFAULT, p)
        assertNull(p.lutId)
        Adjust.entries.forEach { assertEquals(it.default, p[it]) }
    }

    @Test
    fun laterLayersOverrideEarlierPerItem() {
        val recipe = EditLayer().with(Adjust.EXPOSURE, 20f).withLut(LutRef.Use("a"))
        val scene = EditLayer().with(Adjust.EXPOSURE, -10f)
        val photo = EditLayer().with(Adjust.CONTRAST, 5f)
        val p = resolve(recipe, scene, photo)
        assertEquals(-10f, p[Adjust.EXPOSURE])
        assertEquals(5f, p[Adjust.CONTRAST])
        assertEquals("a", p.lutId)
    }

    @Test
    fun explicitNoneLutOverridesInheritedLut() {
        val scene = EditLayer().withLut(LutRef.Use("a"))
        val photo = EditLayer().withLut(LutRef.None)
        assertNull(resolve(scene, photo).lutId)
        assertEquals("a", resolve(scene, EditLayer()).lutId)
    }

    @Test
    fun withClampsToRange() {
        assertEquals(100f, EditLayer().with(Adjust.EXPOSURE, 250f).values[Adjust.EXPOSURE])
        assertEquals(0f, EditLayer().with(Adjust.SHARPNESS, -5f).values[Adjust.SHARPNESS])
    }

    @Test
    fun withoutRestoresInheritance() {
        val scene = EditLayer().with(Adjust.EXPOSURE, 30f)
        val photo = EditLayer().with(Adjust.EXPOSURE, 10f)
        assertEquals(10f, resolve(scene, photo)[Adjust.EXPOSURE])
        assertEquals(30f, resolve(scene, photo.without(Adjust.EXPOSURE))[Adjust.EXPOSURE])
        assertTrue(photo.without(Adjust.EXPOSURE).isEmpty)
    }

    @Test
    fun adjustGroups() {
        assertEquals(17, Adjust.entries.size)
        assertEquals(11, Adjust.color.size)
        assertEquals(6, Adjust.beauty.size)
        assertTrue(Adjust.beauty.all { it.group == AdjustGroup.BEAUTY && it.min == 0f && it.max == 100f && it.default == 0f })
    }

    @Test
    fun withFaceIgnoresColorAndNaNAndClamps() {
        val l = EditLayer()
        assertEquals(l, l.withFace(0, Adjust.EXPOSURE, 10f))
        assertEquals(l, l.withFace(0, Adjust.SKIN_SMOOTH, Float.NaN))
        assertEquals(100f, l.withFace(2, Adjust.SKIN_SMOOTH, 500f).faces[2]?.get(Adjust.SKIN_SMOOTH))
        assertTrue(!l.withFace(2, Adjust.SKIN_SMOOTH, 5f).isEmpty)
    }

    @Test
    fun facesResolvePerFaceAndInherit() {
        val scene = EditLayer().with(Adjust.SKIN_SMOOTH, 40f)
        val photo = EditLayer().withFace(1, Adjust.SKIN_SMOOTH, 70f)
        val p = resolve(scene, photo)
        assertEquals(40f, p.forFace(0, Adjust.SKIN_SMOOTH))
        assertEquals(70f, p.forFace(1, Adjust.SKIN_SMOOTH))
        assertEquals(40f, p[Adjust.SKIN_SMOOTH])
        val later = resolve(scene, photo, EditLayer().withFace(1, Adjust.SKIN_SMOOTH, 10f).withFace(1, Adjust.CHIN_V, 3f))
        assertEquals(10f, later.forFace(1, Adjust.SKIN_SMOOTH))
        assertEquals(3f, later.forFace(1, Adjust.CHIN_V))
        val back = resolve(scene, photo.withoutFace(1, Adjust.SKIN_SMOOTH))
        assertEquals(40f, back.forFace(1, Adjust.SKIN_SMOOTH))
        assertTrue(photo.withoutFace(1, Adjust.SKIN_SMOOTH).isEmpty)
        assertTrue(photo.withoutFace(1, Adjust.SKIN_SMOOTH).faces.isEmpty())
    }

    @Test
    fun plan2JsonHasNoFaces() {
        val l = EditJson.decodeFromString<EditLayer>("""{"lutId":{"type":"none"},"values":{"EXPOSURE":5.0}}""")
        assertTrue(l.faces.isEmpty())
        assertEquals(5f, l.values[Adjust.EXPOSURE])
    }

    @Test
    fun jsonRoundTripWithFaces() {
        val l = EditLayer().with(Adjust.SKIN_WHITEN, 20f).withFace(0, Adjust.FACE_SLIM, 33f).withFace(2, Adjust.NOSE_SLIM, 7f)
        assertEquals(l, EditJson.decodeFromString<EditLayer>(EditJson.encodeToString(l)))
    }

    @Test
    fun jsonRoundTrip() {
        val layer = EditLayer()
            .with(Adjust.EXPOSURE, 12.5f)
            .withLut(LutRef.Use("x"))
        assertEquals(layer, EditJson.decodeFromString<EditLayer>(EditJson.encodeToString(layer)))
        val none = EditLayer().withLut(LutRef.None)
        assertEquals(none, EditJson.decodeFromString<EditLayer>(EditJson.encodeToString(none)))
    }

    @Test
    fun lutRefUsesStableJsonDiscriminators() {
        val json = EditJson.encodeToString(EditLayer().withLut(LutRef.Use("x")))
        assertTrue(json.contains("\"type\":\"use\""), json)
        val none = EditJson.encodeToString(EditLayer().withLut(LutRef.None))
        assertTrue(none.contains("\"type\":\"none\""), none)
    }

    @Test
    fun withIgnoresNaN() {
        val layer = EditLayer().with(Adjust.EXPOSURE, 10f)
        assertEquals(layer, layer.with(Adjust.EXPOSURE, Float.NaN))
        assertEquals(EditLayer(), EditLayer().with(Adjust.CONTRAST, Float.NaN))
    }

    @Test
    fun jsonIgnoresUnknownKeys() {
        val layer = EditJson.decodeFromString<EditLayer>("""{"values":{},"future":1}""")
        assertTrue(layer.isEmpty)
    }
}
