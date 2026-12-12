package com.tetherlut.edit.session

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.PatchRef
import com.tetherlut.edit.PushStroke
import com.tetherlut.edit.ai.SuggestionOption
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SessionOpsSuggestionTest {
    private fun session(layer: EditLayer): Session {
        val s = SceneRules.addPhoto(Session(id = "x", name = "x", createdAtMs = 0L), photo("a", 0L), 600_000L) { "s1" }
        return SessionOps.edit(s, EditTarget.PHOTO, "a") { layer }
    }

    private fun opt(lut: String?, vararg v: Pair<Adjust, Float>) = SuggestionOption("t", "e", lut, mapOf(*v))

    private val base = EditLayer(lutId = LutRef.Use("old"))
        .with(Adjust.EXPOSURE, 10f).with(Adjust.SKIN_SMOOTH, 30f).with(Adjust.GRAIN, 5f)
        .withFace(0, Adjust.SKIN_WHITEN, 20f).withPerson(0, Adjust.BODY_SLIM, 15f)
        .copy(
            legStart = 0.4f,
            pushes = listOf(PushStroke(0.1f, 0.1f, 0.2f, 0.2f, 0.1f)),
            patches = listOf(PatchRef("p1", 0f, 0f, 1f, 1f)),
        )

    @Test
    fun replacesAllPhotoValuesAndKeepsStructure() {
        val s = SessionOps.applySuggestion(session(base), "a", base, opt("new", Adjust.CONTRAST to 25f))
        val l = s.photos.getValue("a").layer
        assertEquals(mapOf(Adjust.CONTRAST to 25f), l.values)
        assertEquals(LutRef.Use("new"), l.lutId)
        assertEquals(base.faces, l.faces)
        assertEquals(base.people, l.people)
        assertEquals(base.legStart, l.legStart)
        assertEquals(base.pushes, l.pushes)
        assertEquals(base.patches, l.patches)
    }

    @Test
    fun nullLutKeepsBaseLut() {
        val s = SessionOps.applySuggestion(session(base), "a", base, opt(null, Adjust.CONTRAST to 5f))
        assertEquals(LutRef.Use("old"), s.photos.getValue("a").layer.lutId)
    }

    @Test
    fun exactlyOneHistoryStep() {
        val s0 = session(base)
        val before = s0.photos.getValue("a").history
        val s = SessionOps.applySuggestion(s0, "a", base, opt("new", Adjust.CONTRAST to 25f))
        val after = s.photos.getValue("a").history
        assertEquals(before.index + 1, after.index)
        assertEquals(base, SessionOps.undo(s, "a").photos.getValue("a").layer)
        assertTrue(after.canUndo)
    }

    @Test
    fun patchAddedAfterAskSurvivesApplyAndDiscard() {
        val s0 = SessionOps.addPatch(session(base), "a", PatchRef("late", 0f, 0f, 0.5f, 0.5f))
        val applied = SessionOps.applySuggestion(s0, "a", base, opt("new", Adjust.CONTRAST to 25f))
        val l = applied.photos.getValue("a").layer
        assertEquals(listOf(PatchRef("p1", 0f, 0f, 1f, 1f), PatchRef("late", 0f, 0f, 0.5f, 0.5f)), l.patches)
        assertEquals(mapOf(Adjust.CONTRAST to 25f), l.values)
        val b = SessionOps.applySuggestion(applied, "a", base, opt(null, Adjust.SATURATION to 7f))
        assertEquals(2, b.photos.getValue("a").layer.patches.size)
        val discarded = SessionOps.discardSuggestion(b, "a", base)
        val d = discarded.photos.getValue("a").layer
        assertEquals(base.values, d.values)
        assertEquals(base.lutId, d.lutId)
        assertEquals(2, d.patches.size)
        assertEquals(b.photos.getValue("a").history.index + 1, discarded.photos.getValue("a").history.index)
    }

    @Test
    fun discardWithNothingChangedIsNoOp() {
        val s = session(base)
        assertEquals(s, SessionOps.discardSuggestion(s, "a", base))
    }

    @Test
    fun secondOptionWithSameBaseDoesNotAccumulate() {
        var s = SessionOps.applySuggestion(session(base), "a", base, opt("a1", Adjust.CONTRAST to 25f, Adjust.VIGNETTE to 10f))
        s = SessionOps.applySuggestion(s, "a", base, opt(null, Adjust.SATURATION to 7f))
        val l = s.photos.getValue("a").layer
        assertEquals(mapOf(Adjust.SATURATION to 7f), l.values)
        assertEquals(LutRef.Use("old"), l.lutId)
    }
}
