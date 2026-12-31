package com.tetherlut.edit.session

import com.tetherlut.edit.video.VideoStyle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SavedItemsTest {
    private fun photo(id: String, name: String, saved: Boolean) = Photo(
        id = id, file = "$id.jpg", displayName = name, source = PhotoSource.CAMERA, captureTimeMs = 0, addedAtMs = 0,
        saved = if (saved) SavedInfo("content://p/$id", "rk", 10) else null,
    )

    private val session = Session(
        id = "s", name = "S", createdAtMs = 0,
        photos = listOf(photo("1", "DSC1.JPG", true), photo("2", "DSC2.JPG", false)).associateBy { it.id },
        collages = listOf(Collage("k", "t", createdAtMs = 0, saved = SavedInfo("content://c/k", "rk", 20))),
        videos = listOf(
            VideoClip(
                "v1", 5, "Lan_video_20261213_101500.mp4", 15_000, VideoStyle.NHE_NHANG, listOf("p:1"),
                withMusic = false, withLogo = false, saved = SavedInfo("content://v/v1", "rk", 30),
            ),
        ),
    )

    @Test
    fun listsSavedPhotosCollagesAndVideosWithDriveNames() {
        val all = SavedItems.all(session).associateBy { it.key }
        assertEquals(setOf("p:1", "c:k", "v:v1"), all.keys)
        assertEquals("DSC1_TL.jpg", all.getValue("p:1").driveFileName)
        assertEquals("TetherLUT_k.jpg", all.getValue("c:k").driveFileName)
        assertEquals("Lan_video_20261213_101500.mp4", all.getValue("v:v1").driveFileName)
        assertEquals(30L, all.getValue("v:v1").saved.savedAtMs)
    }

    @Test
    fun videoFallbackNameIsMp4() {
        assertEquals("TetherLUT_v9.mp4", SavedItems.videoFallbackName("v9"))
    }

    @Test
    fun findByKey() {
        assertNotNull(SavedItems.find(session, "v:v1"))
        assertNull(SavedItems.find(session, "v:nope"))
        assertNull(SavedItems.find(session, "p:2"))
    }
}
