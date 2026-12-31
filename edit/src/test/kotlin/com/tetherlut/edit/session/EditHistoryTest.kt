package com.tetherlut.edit.session

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditLayer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EditHistoryTest {
    private fun l(v: Float) = EditLayer().with(Adjust.EXPOSURE, v)

    @Test
    fun undoRedoWalkStates() {
        var h = EditHistory().push(l(1f)).push(l(2f)).push(l(3f))
        assertTrue(h.canUndo)
        assertFalse(h.canRedo)
        val (h1, s1) = h.undo()!!
        assertEquals(l(2f), s1)
        val (h2, s2) = h1.undo()!!
        assertEquals(l(1f), s2)
        assertNull(h2.undo())
        val (h3, s3) = h2.redo()!!
        assertEquals(l(2f), s3)
        h = h3
        assertTrue(h.canRedo)
    }

    @Test
    fun pushDropsRedoBranch() {
        val h = EditHistory().push(l(1f)).push(l(2f)).push(l(3f)).undo()!!.first.push(l(9f))
        assertFalse(h.canRedo)
        assertEquals(listOf(l(1f), l(2f), l(9f)), h.states)
        assertEquals(l(2f), h.undo()!!.second)
    }

    @Test
    fun keepsAtMost200States() {
        var h = EditHistory()
        repeat(205) { h = h.push(l((it % 100).toFloat())) }
        assertEquals(200, h.states.size)
        assertEquals(199, h.index)
    }

    @Test
    fun emptyHistoryCannotUndoOrRedo() {
        val h = EditHistory()
        assertFalse(h.canUndo)
        assertFalse(h.canRedo)
        assertNull(h.undo())
        assertNull(h.redo())
    }
}
