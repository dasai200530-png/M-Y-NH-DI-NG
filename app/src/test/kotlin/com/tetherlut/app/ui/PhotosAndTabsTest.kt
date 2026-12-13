package com.tetherlut.app.ui

import com.tetherlut.app.ui.photos.PhotoFilter
import com.tetherlut.app.ui.photos.PhotosLogic
import com.tetherlut.edit.quality.QualityFlag
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.PhotoSource
import com.tetherlut.edit.session.SavedInfo
import com.tetherlut.edit.session.Session
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhotosAndTabsTest {
    private fun photo(id: String, t: Long, saved: Boolean = false) = Photo(
        id = id,
        file = "$id.jpg",
        displayName = "$id.JPG",
        source = PhotoSource.CAMERA,
        captureTimeMs = t,
        addedAtMs = t,
        saved = if (saved) SavedInfo("content://x/$id", "k", t) else null,
    )

    private val session = Session(
        id = "s1",
        name = "Khách 1",
        createdAtMs = 0,
        photos = listOf(photo("a", 1), photo("b", 3, saved = true), photo("c", 2)).associateBy { it.id },
    )

    @Test
    fun `anh moi nhat len dau`() {
        assertEquals(listOf("b", "c", "a"), PhotosLogic.ordered(session))
    }

    @Test
    fun `loc da luu chua luu can xem`() {
        val all = PhotosLogic.ordered(session)
        val flags = mapOf("c" to setOf(QualityFlag.BLURRY), "a" to emptySet())
        assertEquals(all, PhotosLogic.filter(session, all, PhotoFilter.ALL, flags))
        assertEquals(listOf("b"), PhotosLogic.filter(session, all, PhotoFilter.SAVED, flags))
        assertEquals(listOf("c", "a"), PhotosLogic.filter(session, all, PhotoFilter.UNSAVED, flags))
        assertEquals(listOf("c"), PhotosLogic.filter(session, all, PhotoFilter.FLAGGED, flags))
    }

    @Test
    fun `tab theo man dang mo`() {
        assertEquals(MainTab.CHUP, MainTab.forRoute(Routes.SESSION))
        assertEquals(MainTab.ANH, MainTab.forRoute(Routes.PHOTOS))
        assertEquals(MainTab.KHACH, MainTab.forRoute(Routes.SESSIONS))
        assertEquals(MainTab.GUI, MainTab.forRoute(Routes.PICK))
        assertEquals(MainTab.GUI, MainTab.forRoute(Routes.QR))
        assertEquals(MainTab.CAI_DAT, MainTab.forRoute(Routes.SETTINGS))
        assertNull(MainTab.forRoute(Routes.EDITOR))
        assertNull(MainTab.forRoute(null))
    }
}
