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
        assertEquals(62, Adjust.entries.size)
        assertEquals(13, Adjust.effects.size)
        assertEquals(35, Adjust.color.size)
        assertEquals(14, Adjust.beauty.size)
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
    fun adjustCountsAndScopes() {
        assertEquals(62, Adjust.entries.size)
        assertEquals(13, Adjust.effects.size)
        assertEquals(35, Adjust.color.size)
        assertEquals(14, Adjust.beauty.size)
        assertNull(Adjust.EXPOSURE.scope)
        listOf(Adjust.SKIN_SMOOTH, Adjust.SKIN_EVEN, Adjust.SKIN_WHITEN, Adjust.FACE_SLIM, Adjust.CHIN_V, Adjust.EYE_ENLARGE, Adjust.NOSE_SLIM)
            .forEach { assertEquals(BeautyScope.FACE, it.scope) }
        listOf(Adjust.BODY_SLIM, Adjust.WAIST_SLIM, Adjust.ARM_SLIM).forEach { assertEquals(BeautyScope.PERSON, it.scope) }
        listOf(Adjust.LEG_LENGTHEN, Adjust.CLOTHES_SMOOTH).forEach { assertEquals(BeautyScope.GLOBAL, it.scope) }
        assertEquals("Thon người", Adjust.BODY_SLIM.labelVi)
        assertEquals("Kéo chân", Adjust.LEG_LENGTHEN.labelVi)
    }

    @Test
    fun withFaceIgnoresNonFaceScope() {
        val l = EditLayer()
        assertEquals(l, l.withFace(0, Adjust.BODY_SLIM, 50f))
        assertEquals(l, l.withFace(0, Adjust.LEG_LENGTHEN, 50f))
        assertEquals(l, l.withFace(0, Adjust.EXPOSURE, 50f))
    }

    @Test
    fun withPersonOnlyPersonScope() {
        val l = EditLayer().with(Adjust.BODY_SLIM, 20f).withPerson(1, Adjust.BODY_SLIM, 60f)
        assertEquals(l, l.withPerson(1, Adjust.FACE_SLIM, 5f))
        assertEquals(l, l.withPerson(1, Adjust.LEG_LENGTHEN, 5f))
        val p = resolve(l)
        assertEquals(60f, p.forPerson(1, Adjust.BODY_SLIM))
        assertEquals(20f, p.forPerson(0, Adjust.BODY_SLIM))
        assertTrue(l.withoutPerson(1, Adjust.BODY_SLIM).people.isEmpty())
        assertEquals(EditLayer().withPerson(0, Adjust.ARM_SLIM, 500f).people[0]?.get(Adjust.ARM_SLIM), 100f)
    }

    @Test
    fun resolveMergesPeopleAndLegStartLaterWins() {
        val a = EditLayer().withPerson(0, Adjust.BODY_SLIM, 10f).withPerson(1, Adjust.ARM_SLIM, 5f).copy(legStart = 0.5f)
        val b = EditLayer().withPerson(0, Adjust.WAIST_SLIM, 30f).withPerson(1, Adjust.ARM_SLIM, 7f).copy(legStart = 0.6f)
        val p = resolve(a, b)
        assertEquals(mapOf(0 to mapOf(Adjust.BODY_SLIM to 10f, Adjust.WAIST_SLIM to 30f), 1 to mapOf(Adjust.ARM_SLIM to 7f)), p.people)
        assertEquals(0.6f, p.legStart)
        assertEquals(0.5f, resolve(a, EditLayer()).legStart)
    }

    @Test
    fun resolveTakesBrushDataOnlyFromLastLevel() {
        val push = PushStroke(1f, 2f, 0.1f, 0.01f, 0.02f)
        val dot = RestoreDot(3f, 4f, 0.2f)
        val patch = PatchRef("a", 0.1f, 0.1f, 0.2f, 0.2f)
        val scene = EditLayer(pushes = listOf(push), restores = listOf(dot), patches = listOf(patch))
        val p = resolve(scene, EditLayer())
        assertTrue(p.pushes.isEmpty() && p.restores.isEmpty() && p.patches.isEmpty())
        val photo = EditLayer(pushes = listOf(push), restores = listOf(dot), patches = listOf(patch))
        val q = resolve(EditLayer(), photo)
        assertEquals(listOf(push), q.pushes)
        assertEquals(listOf(dot), q.restores)
        assertEquals(listOf(patch), q.patches)
    }

    @Test
    fun isEmptyCountsNewFields() {
        assertTrue(EditLayer().isEmpty)
        assertEquals(false, EditLayer().withPerson(0, Adjust.BODY_SLIM, 1f).isEmpty)
        assertEquals(false, EditLayer(legStart = 0.5f).isEmpty)
        assertEquals(false, EditLayer(pushes = listOf(PushStroke(0f, 0f, 1f, 0f, 0f))).isEmpty)
        assertEquals(false, EditLayer(restores = listOf(RestoreDot(0f, 0f, 1f))).isEmpty)
        assertEquals(false, EditLayer(patches = listOf(PatchRef("a", 0f, 0f, 1f, 1f))).isEmpty)
    }

    @Test
    fun newFieldsRoundTripJsonAndPlan3JsonStillReads() {
        val l = EditLayer().withPerson(2, Adjust.BODY_SLIM, 40f).copy(
            legStart = 0.5f,
            pushes = listOf(PushStroke(1f, 2f, 0.1f, 0.01f, 0.02f)),
            restores = listOf(RestoreDot(3f, 4f, 0.2f)),
            patches = listOf(PatchRef("a", 0.1f, 0.1f, 0.2f, 0.2f)),
        )
        assertEquals(l, EditJson.decodeFromString<EditLayer>(EditJson.encodeToString(l)))
        val old = EditJson.decodeFromString<EditLayer>("""{"lutId":{"type":"use","id":"x"},"values":{"EXPOSURE":10.0},"faces":{"1":{"FACE_SLIM":20.0}}}""")
        assertEquals(10f, old.values[Adjust.EXPOSURE])
        assertEquals(20f, old.faces[1]?.get(Adjust.FACE_SLIM))
        assertTrue(old.people.isEmpty() && old.pushes.isEmpty() && old.legStart == null)
    }

    @Test
    fun jsonIgnoresUnknownKeys() {
        val layer = EditJson.decodeFromString<EditLayer>("""{"values":{},"future":1}""")
        assertTrue(layer.isEmpty)
    }

    @Test
    fun effectItemsInOrderWithRangesAndLabels() {
        val got = Adjust.effects.map { listOf(it.name, it.min, it.max, it.default, it.labelVi) }
        assertEquals(
            listOf(
                listOf("GRAIN", 0f, 100f, 0f, "Hạt film"),
                listOf("VIGNETTE", -100f, 100f, 0f, "Tối góc"),
                listOf("LIGHT_LEAK", 0f, 100f, 0f, "Lóa sáng"),
                listOf("BG_BLUR", 0f, 100f, 0f, "Xóa phông"),
                listOf("BLOOM", 0f, 100f, 0f, "Phát sáng"),
                listOf("HALATION", 0f, 100f, 0f, "Viền sáng"),
                listOf("BW", 0f, 100f, 0f, "Đen trắng"),
                listOf("BW_TONE", -100f, 100f, 0f, "Tông đen trắng"),
                listOf("SPLIT_AMOUNT", 0f, 100f, 0f, "Tách tông"),
                listOf("SPLIT_SHADOW_HUE", 0f, 360f, 210f, "Màu vùng tối"),
                listOf("SPLIT_HIGHLIGHT_HUE", 0f, 360f, 40f, "Màu vùng sáng"),
                listOf("CLARITY", -100f, 100f, 0f, "Rõ nét"),
                listOf("DEHAZE", -100f, 100f, 0f, "Khử mờ"),
            ),
            got,
        )
        assertTrue(Adjust.effects.all { it.group == AdjustGroup.EFFECT && it.scope == null })
    }

    @Test
    fun plan4JsonWithoutEffectsStillReads() {
        val old = EditJson.decodeFromString<EditLayer>("""{"values":{"SKIN_SMOOTH":30.0,"EXPOSURE":5.0},"restores":[{"cx":1.0,"cy":2.0,"r":0.1}]}""")
        assertEquals(30f, old.values[Adjust.SKIN_SMOOTH])
        assertEquals(0f, resolve(old)[Adjust.GRAIN])
        assertEquals(210f, resolve(old)[Adjust.SPLIT_SHADOW_HUE])
    }
}
