package com.tetherlut.app.ui.share

import com.tetherlut.edit.drive.DriveShare
import com.tetherlut.edit.session.Collage
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.PhotoSource
import com.tetherlut.edit.session.SavedInfo
import com.tetherlut.edit.session.Scene
import com.tetherlut.edit.session.Session
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClientPickLogicTest {
    private fun saved() = SavedInfo("content://x", "k", 1L)

    private fun photo(id: String, saved: Boolean) = Photo(
        id = id, file = "$id.jpg", displayName = "$id.jpg", source = PhotoSource.LIBRARY,
        captureTimeMs = 0, addedAtMs = 0, saved = if (saved) saved() else null,
    )

    private fun session(
        scenes: List<Scene>,
        photos: List<Photo>,
        collages: List<Collage> = emptyList(),
    ) = Session("s", "Buổi", 0L, scenes = scenes, photos = photos.associateBy { it.id }, collages = collages)

    private fun share(created: Long, keys: List<String> = emptyList(), copied: Set<String> = emptySet()) =
        DriveShare("id$created", "f$created", "https://x/$created", created, keys, copied)

    @Test
    fun savedUrisKeepOrderAndSkipUnsaved() {
        val s = session(
            listOf(Scene("a", "A", photoIds = listOf("p1", "p2"))),
            listOf(
                photo("p1", true).copy(saved = SavedInfo("content://p1", "k", 1)),
                photo("p2", false),
            ),
            listOf(Collage("c1", "t", createdAtMs = 0, saved = SavedInfo("content://c1", "k", 2))),
        )
        assertEquals(
            listOf("content://c1", "content://p1"),
            ClientPickLogic.savedUris(s, listOf("c:c1", "p:p2", "p:p1", "p:zz", "v:x")),
        )
    }

    @Test
    fun daysLeftRoundsUpAndNeverNegative() {
        val day = 86_400_000L
        val sh = share(0)
        assertEquals(7, ClientPickLogic.daysLeft(sh, 0, 7))
        assertEquals(7, ClientPickLogic.daysLeft(sh, 1, 7))
        assertEquals(1, ClientPickLogic.daysLeft(sh, 6 * day + 5, 7))
        assertEquals(0, ClientPickLogic.daysLeft(sh, 7 * day, 7))
        assertEquals(0, ClientPickLogic.daysLeft(sh, 9 * day, 7))
    }

    @Test
    fun onlySavedItemsPickable() {
        val s = session(
            listOf(Scene("a", "A", photoIds = listOf("p1", "p2", "p3"))),
            listOf(photo("p1", true), photo("p2", false), photo("p3", true)),
        )
        assertEquals(listOf("p:p1", "p:p3"), ClientPickLogic.pickable(s))
    }

    @Test
    fun savedCollageHasCPrefix() {
        val s = session(
            listOf(Scene("a", "A", photoIds = listOf("p1"))),
            listOf(photo("p1", true)),
            listOf(
                Collage("c1", "t", createdAtMs = 5, saved = saved()),
                Collage("c2", "t", createdAtMs = 6, saved = null),
            ),
        )
        assertEquals(listOf("p:p1", "c:c1"), ClientPickLogic.pickable(s))
    }

    @Test
    fun orderedByScene() {
        val s = session(
            listOf(Scene("a", "A", photoIds = listOf("p2")), Scene("b", "B", photoIds = listOf("p1", "p3"))),
            listOf(photo("p1", true), photo("p2", true), photo("p3", true)),
        )
        assertEquals(listOf("p:p2", "p:p1", "p:p3"), ClientPickLogic.pickable(s))
    }

    @Test
    fun disabledReasonPriority() {
        assertEquals("Chưa đăng nhập Google Drive", ClientPickLogic.createDisabledReason(false, false, 0))
        assertEquals("Không có mạng", ClientPickLogic.createDisabledReason(false, true, 0))
        assertEquals("Chưa chọn ảnh", ClientPickLogic.createDisabledReason(true, true, 0))
        assertNull(ClientPickLogic.createDisabledReason(true, true, 2))
    }

    @Test
    fun progressCountsCopiedIntersectKeys() {
        val sh = share(1, listOf("p:a", "p:b", "c:c"), setOf("p:a", "gone"))
        assertEquals(1 to 3, ClientPickLogic.progress(sh))
    }

    @Test
    fun expiredSharesHidden() {
        val day = 86_400_000L
        val now = 100 * day
        val fresh = share(now - 2 * day)
        val edge = share(now - 7 * day)
        val old = share(now - 8 * day)
        assertEquals(listOf(fresh), ClientPickLogic.activeShares(listOf(old, fresh, edge), now, 7))
    }

    @Test
    fun activeSharesNewestFirst() {
        val a = share(10)
        val b = share(20)
        assertEquals(listOf(b, a), ClientPickLogic.activeShares(listOf(a, b), 30, 7))
    }

    @Test
    fun copyLinkUsesFolderIdWhenLinkBlank() {
        val blank = DriveShare("i", "FOLD", "", 1, emptyList())
        assertEquals("https://drive.google.com/drive/folders/FOLD", ClientPickLogic.shareLink(blank))
        assertEquals("https://x/1", ClientPickLogic.shareLink(share(1)))
    }

    @Test
    fun itemNoun() {
        assertEquals("video", ClientPickLogic.itemNoun(listOf("v:1")))
        assertEquals("ảnh", ClientPickLogic.itemNoun(listOf("v:1", "p:a")))
        assertEquals("ảnh", ClientPickLogic.itemNoun(emptyList()))
    }
}
