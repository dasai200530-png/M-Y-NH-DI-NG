package com.tetherlut.edit.tablet

import com.tetherlut.edit.quality.QualityFlag
import com.tetherlut.edit.session.Collage
import com.tetherlut.edit.session.Cull
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.PhotoSource
import com.tetherlut.edit.session.SavedInfo
import com.tetherlut.edit.session.Session
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TabletVisibilityTest {

    private fun photo(id: String, savedAt: Long?) = Photo(
        id = id, file = "$id.jpg", displayName = id, source = PhotoSource.CAMERA,
        captureTimeMs = 0, addedAtMs = 0,
        saved = savedAt?.let { SavedInfo("content://$id", "rk", it) },
    )

    private val session = Session(
        id = "s", name = "n", createdAtMs = 0,
        photos = listOf(photo("a", 5), photo("b", 6), photo("c", null)).associateBy { it.id },
        collages = listOf(
            Collage("x", "t", createdAtMs = 0, saved = SavedInfo("content://x", "rk", 9)),
            Collage("y", "t", createdAtMs = 0),
        ),
    )
    private val pickable = listOf("p:a", "p:b", "c:x", "p:zz")
    private val flagged = mapOf("b" to setOf(QualityFlag.EYES_CLOSED))

    @Test
    fun `hides flagged photos but not collages`() {
        assertEquals(
            listOf(TabletItem("p:a", 5), TabletItem("c:x", 9)),
            TabletVisibility.items(session, pickable, flagged, true),
        )
    }

    @Test
    fun `shows flagged when not hiding`() {
        assertEquals(
            listOf(TabletItem("p:a", 5), TabletItem("p:b", 6), TabletItem("c:x", 9)),
            TabletVisibility.items(session, pickable, flagged, false),
        )
    }

    @Test
    fun `empty flag set means visible`() {
        val items = TabletVisibility.items(session, pickable, mapOf("b" to emptySet()), true)
        assertEquals(listOf("p:a", "p:b", "c:x"), items.map { it.key })
    }

    @Test
    fun `hides photos the photographer rejected`() {
        val b = session.photos.getValue("b").copy(cull = Cull.REJECT)
        val s2 = session.copy(photos = session.photos + ("b" to b))
        val items = TabletVisibility.items(s2, pickable, emptyMap(), false)
        assertEquals(listOf("p:a", "c:x"), items.map { it.key })
    }

    @Test
    fun `drops unsaved and unknown keys and keeps pickable order`() {
        val items = TabletVisibility.items(session, listOf("c:x", "p:c", "c:y", "p:zz", "p:a", "q:1"), emptyMap(), true)
        assertEquals(listOf("c:x", "p:a"), items.map { it.key })
    }
}
