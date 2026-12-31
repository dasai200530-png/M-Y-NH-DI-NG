package com.tetherlut.edit.video

import com.tetherlut.edit.drive.DriveShare
import com.tetherlut.edit.session.Collage
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.PhotoSource
import com.tetherlut.edit.session.SavedInfo
import com.tetherlut.edit.session.Session
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class VideoPicksTest {
    private fun share(t: Long, keys: List<String>) =
        DriveShare(id = "s$t", folderId = "f", link = "l", createdAtMs = t, itemKeys = keys)

    private val saved = SavedInfo("content://x", "k", 1L)

    private fun photo(id: String, isSaved: Boolean) = Photo(
        id = id, file = "$id.jpg", displayName = id, source = PhotoSource.CAMERA,
        captureTimeMs = 0, addedAtMs = 0, saved = if (isSaved) saved else null,
    )

    private fun collage(id: String, isSaved: Boolean) = Collage(
        id = id, templateId = "t", createdAtMs = 0, saved = if (isSaved) saved else null,
    )

    @Test
    fun initialUsesNewestShareInPickableOrder() {
        val r = VideoPicks.initial(
            listOf("p:a", "p:b", "p:c", "c:x"),
            listOf(share(1, listOf("p:a")), share(2, listOf("c:x", "p:c", "p:zzz"))),
        )
        assertEquals(listOf("p:c", "c:x"), r)
    }

    @Test
    fun initialWithoutSharesIsEmpty() {
        assertEquals(emptyList<String>(), VideoPicks.initial(listOf("p:a"), emptyList()))
    }

    @Test
    fun initialCapsAt20() {
        val keys = (1..25).map { "p:$it" }
        assertEquals(keys.take(20), VideoPicks.initial(keys, listOf(share(5, keys))))
    }

    @Test
    fun resolveFiltersAndKeepsOrder() {
        val s = Session(
            id = "s", name = "n", createdAtMs = 0,
            photos = mapOf("a" to photo("a", true), "b" to photo("b", false), "d" to photo("d", true)),
            collages = listOf(collage("x", true), collage("y", false)),
        )
        val r = VideoPicks.resolve(
            s,
            listOf("c:x", "p:a", "p:b", "p:nope", "c:nope", "c:y", "v:1", "p:a", "p:d", "c:x"),
        )
        assertEquals(
            listOf(VideoSource.CollageSrc("x"), VideoSource.PhotoSrc("a"), VideoSource.PhotoSrc("d")),
            r,
        )
        assertEquals(listOf("c:x", "p:a", "p:d"), r.map { it.key })
    }

    @Test
    fun initialSkipsNewerVideoOnlyShare() {
        val r = VideoPicks.initial(listOf("p:a", "p:b"), listOf(share(1, listOf("p:a")), share(2, listOf("v:1"))))
        assertEquals(listOf("p:a"), r)
    }

    @Test
    fun resolveCapsAt20() {
        val photos = (1..25).associate { "$it" to photo("$it", true) }
        val s = Session(id = "s", name = "n", createdAtMs = 0, photos = photos)
        assertEquals(20, VideoPicks.resolve(s, (1..25).map { "p:$it" }).size)
    }
}
