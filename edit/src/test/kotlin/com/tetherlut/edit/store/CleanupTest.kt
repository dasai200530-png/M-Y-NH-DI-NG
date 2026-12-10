package com.tetherlut.edit.store

import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.PhotoSource
import com.tetherlut.edit.session.SavedInfo
import com.tetherlut.edit.session.Session
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CleanupTest {
    private val now = 10L * Cleanup.UNSAVED_TTL_MS
    private val day = 24L * 3600 * 1000

    private fun photo(id: String, addedAt: Long, saved: Boolean) =
        Photo(
            id, "originals/$id.jpg", id, PhotoSource.CAMERA, 0L, addedAt,
            saved = if (saved) SavedInfo("u", "k", 1L) else null,
        )

    @Test
    fun expiredUnsavedOnly() {
        val photos = listOf(
            photo("old", now - Cleanup.UNSAVED_TTL_MS - 1, false),
            photo("oldSaved", now - 100 * day, true),
            photo("recent", now - 2 * day, false),
            photo("edge", now - Cleanup.UNSAVED_TTL_MS, false),
        )
        val s = Session("s", "n", 0L, photos = photos.associateBy { it.id })
        assertEquals(setOf("old"), Cleanup.expiredUnsaved(s, now))
    }

    @Test
    fun lowStorage() {
        assertTrue(Cleanup.isLowStorage(Cleanup.LOW_STORAGE_BYTES - 1))
        assertFalse(Cleanup.isLowStorage(Cleanup.LOW_STORAGE_BYTES))
    }
}
