package com.tetherlut.edit.session

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditJson
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.PatchRef
import com.tetherlut.edit.PushStroke
import com.tetherlut.edit.RestoreDot
import com.tetherlut.edit.resolve
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SessionOpsTest {
    private val gap = 10 * 60_000L

    /** Scene s1 = a,b,c ; scene s2 = d,e (far apart). */
    private fun base(): Session {
        var n = 0
        var s = Session(id = "x", name = "x", createdAtMs = 0L)
        listOf("a" to 0L, "b" to 60_000L, "c" to 120_000L, "d" to 10_000_000L, "e" to 10_060_000L).forEach { (id, t) ->
            s = SceneRules.addPhoto(s, photo(id, t), gap) { "s${++n}" }
        }
        return s
    }

    private fun ex(v: Float) = EditLayer().with(Adjust.EXPOSURE, v)

    @Test
    fun resolvedParamsStacksThreeLevels() {
        var s = SessionOps.applyRecipe(base(), "R", ex(10f).with(Adjust.CONTRAST, 1f))
        s = SessionOps.edit(s, EditTarget.SCENE, "a") { it.with(Adjust.CONTRAST, 2f) }
        s = SessionOps.edit(s, EditTarget.PHOTO, "a") { it.with(Adjust.SHADOWS, 3f) }
        val expected = resolve(s.recipeLayer, SessionOps.sceneOf(s, "a").layer, s.photos.getValue("a").layer)
        assertEquals(expected, SessionOps.resolvedParams(s, "a"))
        assertEquals(2f, SessionOps.resolvedParams(s, "a")[Adjust.CONTRAST])
        assertEquals(1f, SessionOps.resolvedParams(s, "d")[Adjust.CONTRAST])
    }

    @Test
    fun photoEditSurvivesRecipeChange() {
        var s = SessionOps.edit(base(), EditTarget.PHOTO, "a") { it.with(Adjust.EXPOSURE, 30f) }
        assertTrue(SessionOps.isEdited(s.photos.getValue("a")))
        assertTrue(s.photos.getValue("a").history.canUndo)
        s = SessionOps.applyRecipe(s, "R", ex(50f))
        assertEquals(30f, SessionOps.resolvedParams(s, "a")[Adjust.EXPOSURE])
        assertEquals(50f, SessionOps.resolvedParams(s, "b")[Adjust.EXPOSURE])
        assertEquals("R", s.recipeName)
    }

    @Test
    fun sceneAndSessionEditsDoNotWritePhotoHistory() {
        var s = SessionOps.edit(base(), EditTarget.SCENE, "a") { it.with(Adjust.EXPOSURE, 5f) }
        s = SessionOps.edit(s, EditTarget.SESSION, "a") { it.with(Adjust.CONTRAST, 5f) }
        assertEquals(5f, SessionOps.sceneOf(s, "b").layer.values[Adjust.EXPOSURE])
        assertEquals(5f, s.recipeLayer.values[Adjust.CONTRAST])
        assertFalse(s.photos.getValue("a").history.canUndo)
        assertFalse(SessionOps.isEdited(s.photos.getValue("a")))
    }

    @Test
    fun undoAfterSingleEditRestoresOriginalLayer() {
        val original = ex(7f)
        var s = base()
        s = s.copy(photos = s.photos + ("a" to s.photos.getValue("a").copy(layer = original)))
        s = SessionOps.edit(s, EditTarget.PHOTO, "a") { it.with(Adjust.EXPOSURE, 40f) }
        assertEquals(ex(40f), s.photos.getValue("a").layer)
        s = SessionOps.undo(s, "a")
        assertEquals(original, s.photos.getValue("a").layer)
        s = SessionOps.redo(s, "a")
        assertEquals(ex(40f), s.photos.getValue("a").layer)
    }

    @Test
    fun undoAfterApplyToSceneThenEditRestoresEmptyLayer() {
        var s = SessionOps.edit(base(), EditTarget.PHOTO, "a") { it.with(Adjust.EXPOSURE, 30f) }
        s = SessionOps.applyPhotoToScene(s, "a")
        s = SessionOps.edit(s, EditTarget.PHOTO, "a") { it.with(Adjust.CONTRAST, 5f) }
        s = SessionOps.undo(s, "a")
        assertTrue(s.photos.getValue("a").layer.isEmpty)
    }

    @Test
    fun undoRedoReturnSameWhenImpossible() {
        val s = base()
        assertSame(s, SessionOps.undo(s, "a"))
        assertSame(s, SessionOps.redo(s, "a"))
    }

    @Test
    fun applyPhotoToSceneMovesEditUpToScene() {
        var s = SessionOps.edit(base(), EditTarget.PHOTO, "a") { it.with(Adjust.EXPOSURE, 30f) }
        s = SessionOps.edit(s, EditTarget.PHOTO, "c") { it.with(Adjust.EXPOSURE, -5f) }
        s = SessionOps.applyPhotoToScene(s, "a")
        assertFalse(SessionOps.isEdited(s.photos.getValue("a")))
        assertEquals(30f, SessionOps.resolvedParams(s, "b")[Adjust.EXPOSURE])
        assertEquals(30f, SessionOps.resolvedParams(s, "a")[Adjust.EXPOSURE])
        assertEquals(-5f, SessionOps.resolvedParams(s, "c")[Adjust.EXPOSURE])
        assertEquals(0f, SessionOps.resolvedParams(s, "d")[Adjust.EXPOSURE])
    }

    @Test
    fun applyPhotoToSceneKeepsSceneValuesPhotoDoesNotSet() {
        var s = SessionOps.edit(base(), EditTarget.SCENE, "a") { it.with(Adjust.CONTRAST, 9f).with(Adjust.EXPOSURE, 1f) }
        s = SessionOps.edit(s, EditTarget.PHOTO, "a") { it.with(Adjust.EXPOSURE, 30f) }
        s = SessionOps.applyPhotoToScene(s, "a")
        val layer = SessionOps.sceneOf(s, "b").layer
        assertEquals(9f, layer.values[Adjust.CONTRAST])
        assertEquals(30f, layer.values[Adjust.EXPOSURE])
    }

    private fun stroke(i: Int) = PushStroke(i.toFloat(), 0f, 0.1f, 0.01f, 0.01f)

    @Test
    fun addPushRejectsThe65thAndUndoRemovesOne() {
        var s = base()
        repeat(64) { s = SessionOps.addPush(s, "a", stroke(it)) }
        assertEquals(64, s.photos.getValue("a").layer.pushes.size)
        assertSame(s, SessionOps.addPush(s, "a", stroke(99)))
        s = SessionOps.undo(s, "a")
        assertEquals(63, s.photos.getValue("a").layer.pushes.size)
        s = SessionOps.redo(s, "a")
        assertEquals(64, s.photos.getValue("a").layer.pushes.size)
    }

    @Test
    fun addRestoresCapsAt256AndIsOneHistoryEntry() {
        var s = SessionOps.addRestores(base(), "a", List(300) { RestoreDot(it.toFloat(), 0f, 1f) })
        assertEquals(256, s.photos.getValue("a").layer.restores.size)
        s = SessionOps.addRestores(s, "a", listOf(RestoreDot(0f, 0f, 1f)))
        assertEquals(256, s.photos.getValue("a").layer.restores.size)
        assertEquals(0, SessionOps.undo(s, "a").photos.getValue("a").layer.restores.size)
    }

    @Test
    fun addAndRemovePatch() {
        val ref = PatchRef("p1", 0.1f, 0.1f, 0.2f, 0.2f)
        var s = SessionOps.addPatch(base(), "a", ref)
        assertEquals(listOf(ref), s.photos.getValue("a").layer.patches)
        s = SessionOps.removePatch(s, "a", "p1")
        assertTrue(s.photos.getValue("a").layer.patches.isEmpty())
        s = SessionOps.undo(s, "a")
        assertEquals(listOf(ref), s.photos.getValue("a").layer.patches)
    }

    @Test
    fun applyPhotoToSceneKeepsPeopleAndBrushDataOnPhoto() {
        var s = SessionOps.edit(base(), EditTarget.PHOTO, "a") {
            it.with(Adjust.BODY_SLIM, 30f).withPerson(1, Adjust.BODY_SLIM, 60f)
        }
        s = SessionOps.addPush(s, "a", stroke(1))
        s = SessionOps.addRestores(s, "a", listOf(RestoreDot(0f, 0f, 1f)))
        s = SessionOps.addPatch(s, "a", PatchRef("p", 0f, 0f, 1f, 1f))
        s = SessionOps.applyPhotoToScene(s, "a")
        val photo = s.photos.getValue("a").layer
        assertEquals(mapOf(1 to mapOf(Adjust.BODY_SLIM to 60f)), photo.people)
        assertEquals(1, photo.pushes.size)
        assertEquals(1, photo.restores.size)
        assertEquals(1, photo.patches.size)
        assertTrue(photo.values.isEmpty())
        assertEquals(30f, SessionOps.sceneOf(s, "b").layer.values[Adjust.BODY_SLIM])
    }

    @Test
    fun applyPhotoToSceneKeepsPhotoLegStartOnPhotoAndSceneLegStartUntouched() {
        var s = SessionOps.edit(base(), EditTarget.SCENE, "a") { it.copy(legStart = 0.4f) }
        s = SessionOps.edit(s, EditTarget.PHOTO, "a") { it.with(Adjust.LEG_LENGTHEN, 50f).copy(legStart = 0.7f) }
        s = SessionOps.applyPhotoToScene(s, "a")
        assertEquals(0.7f, s.photos.getValue("a").layer.legStart)
        assertEquals(0.4f, SessionOps.sceneOf(s, "b").layer.legStart)
        assertEquals(50f, SessionOps.sceneOf(s, "b").layer.values[Adjust.LEG_LENGTHEN])
        assertNull(s.photos.getValue("a").layer.values[Adjust.LEG_LENGTHEN])
        assertEquals(0.7f, SessionOps.resolvedParams(s, "a").legStart)
        assertEquals(0.4f, SessionOps.resolvedParams(s, "b").legStart)
    }

    @Test
    fun applyPhotoToSceneKeepsPerFaceEditsOnPhoto() {
        var s = SessionOps.edit(base(), EditTarget.PHOTO, "a") {
            it.withLut(LutRef.Use("warm")).with(Adjust.SKIN_SMOOTH, 30f).withFace(1, Adjust.FACE_SLIM, 60f)
        }
        s = SessionOps.applyPhotoToScene(s, "a")
        val photo = s.photos.getValue("a").layer
        assertEquals(mapOf(1 to mapOf(Adjust.FACE_SLIM to 60f)), photo.faces)
        assertTrue(photo.values.isEmpty())
        assertNull(photo.lutId)
        val scene = SessionOps.sceneOf(s, "b").layer
        assertEquals(LutRef.Use("warm"), scene.lutId)
        assertEquals(30f, scene.values[Adjust.SKIN_SMOOTH])
        assertTrue(scene.faces.isEmpty())
        assertEquals(60f, SessionOps.resolvedParams(s, "a").forFace(1, Adjust.FACE_SLIM))
        assertEquals(0f, SessionOps.resolvedParams(s, "b").forFace(1, Adjust.FACE_SLIM))
    }

    @Test
    fun mergeScenesMovesPhotosAndTakesKeptLayer() {
        var s = SessionOps.edit(base(), EditTarget.SCENE, "a") { it.with(Adjust.EXPOSURE, 10f) }
        s = SessionOps.edit(s, EditTarget.PHOTO, "d") { it.with(Adjust.CONTRAST, 4f) }
        val keep = SessionOps.sceneOf(s, "a").id
        val merge = SessionOps.sceneOf(s, "d").id
        s = SessionOps.mergeScenes(s, keep, merge)
        assertEquals(1, s.scenes.size)
        assertEquals(listOf("a", "b", "c", "d", "e"), s.scenes[0].photoIds)
        assertEquals(10f, SessionOps.resolvedParams(s, "e")[Adjust.EXPOSURE])
        assertEquals(4f, SessionOps.resolvedParams(s, "d")[Adjust.CONTRAST])
    }

    @Test
    fun splitSceneCopiesLayerAndMovesTail() {
        var s = SessionOps.edit(base(), EditTarget.SCENE, "a") { it.with(Adjust.EXPOSURE, 10f) }
        val id = SessionOps.sceneOf(s, "a").id
        s = SessionOps.splitScene(s, id, "b") { "new" }
        assertEquals(listOf(listOf("a"), listOf("b", "c"), listOf("d", "e")), s.scenes.map { it.photoIds })
        assertEquals("new", s.scenes[1].id)
        assertEquals(ex(10f), s.scenes[1].layer)
        assertEquals(10f, SessionOps.resolvedParams(s, "c")[Adjust.EXPOSURE])
    }

    @Test
    fun renameScene() {
        val s = base()
        val id = s.scenes[0].id
        assertEquals("Chân dung", SessionOps.renameScene(s, id, "Chân dung").scenes[0].name)
    }

    @Test
    fun removePhotosDropsEmptyScenes() {
        val s = SessionOps.removePhotos(base(), setOf("d", "e", "a"))
        assertEquals(listOf(listOf("b", "c")), s.scenes.map { it.photoIds })
        assertEquals(setOf("b", "c"), s.photos.keys)
    }

    @Test
    fun clearLutEverywhereInheritsAgain() {
        var s = SessionOps.applyRecipe(base(), "R", EditLayer().withLut(LutRef.Use("a")))
        s = SessionOps.edit(s, EditTarget.SCENE, "a") { it.withLut(LutRef.Use("a")).with(Adjust.EXPOSURE, 3f) }
        s = SessionOps.edit(s, EditTarget.PHOTO, "d") { it.withLut(LutRef.Use("a")) }
        s = SessionOps.edit(s, EditTarget.PHOTO, "e") { it.withLut(LutRef.Use("other")) }
        s = SessionOps.clearLutEverywhere(s, "a")
        assertNull(s.recipeLayer.lutId)
        assertNull(SessionOps.sceneOf(s, "a").layer.lutId)
        assertEquals(3f, SessionOps.sceneOf(s, "a").layer.values[Adjust.EXPOSURE])
        assertNull(s.photos.getValue("d").layer.lutId)
        assertTrue(s.photos.getValue("d").history.states.none { it.lutId == LutRef.Use("a") })
        assertEquals(LutRef.Use("other"), s.photos.getValue("e").layer.lutId)
    }

    @Test
    fun removePhotosEmptiesCollageSlots() {
        val c = Collage(
            id = "c1", templateId = "grid-4", createdAtMs = 0L,
            slots = mapOf(0 to CollageSlot("a"), 1 to CollageSlot("b"), 2 to CollageSlot("a", zoom = 2f)),
        )
        val s = SessionOps.removePhotos(SessionOps.addCollage(base(), c), setOf("a"))
        assertEquals(setOf(1), s.collages.single().slots.keys)
        assertEquals("b", s.collages.single().slots.getValue(1).photoId)
    }

    @Test
    fun collageAddUpdateRemove() {
        val c = Collage(id = "c1", templateId = "grid-4", createdAtMs = 5L)
        var s = SessionOps.addCollage(base(), c)
        s = SessionOps.updateCollage(s, "c1") { it.copy(texts = mapOf("date" to "x")) }
        assertEquals(mapOf("date" to "x"), s.collages.single().texts)
        s = SessionOps.removeCollage(s, "c1")
        assertTrue(s.collages.isEmpty())
    }

    @Test
    fun collageSurvivesJsonRoundTrip() {
        val c = Collage("c1", "booth-3", mapOf(2 to CollageSlot("a", 1.5f, 0.2f, -0.3f)), mapOf("t" to "Hi"), 9L)
        val s = SessionOps.addCollage(Session(id = "x", name = "x", createdAtMs = 0L), c)
        val back = EditJson.decodeFromString(Session.serializer(), EditJson.encodeToString(Session.serializer(), s))
        assertEquals(s, back)
    }

    @Test
    fun plan4SessionJsonStillDecodes() {
        val json = """{"id":"x","name":"Buổi","createdAtMs":1,"scenes":[],"photos":{}}"""
        val s = EditJson.decodeFromString(Session.serializer(), json)
        assertTrue(s.collages.isEmpty())
    }

    private fun clip(id: String) = VideoClip(
        id = id, createdAtMs = 5, fileName = "$id.mp4", durationMs = 15_000, style = com.tetherlut.edit.video.VideoStyle.NHE_NHANG,
        itemKeys = listOf("p:a"), withMusic = false, withLogo = true, saved = SavedInfo("content://v/$id", "rk", 9),
    )

    @Test
    fun addVideoAppendsAndRemoveVideoRemovesOnlyThatId() {
        var s = Session(id = "x", name = "x", createdAtMs = 0L)
        s = SessionOps.addVideo(s, clip("v1"))
        s = SessionOps.addVideo(s, clip("v2"))
        assertEquals(listOf("v1", "v2"), s.videos.map { it.id })
        s = SessionOps.removeVideo(s, "v1")
        assertEquals(listOf("v2"), s.videos.map { it.id })
    }

    @Test
    fun oldJsonWithoutVideosLoadsAndClipRoundTrips() {
        val old = EditJson.decodeFromString(Session.serializer(), """{"id":"s","name":"n","createdAtMs":1}""")
        assertTrue(old.videos.isEmpty())
        val s = SessionOps.addVideo(old, clip("v1"))
        val back = EditJson.decodeFromString(Session.serializer(), EditJson.encodeToString(Session.serializer(), s))
        assertEquals(s, back)
    }
}
