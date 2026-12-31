package com.tetherlut.edit.drive

import com.tetherlut.edit.session.Collage
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.PhotoSource
import com.tetherlut.edit.session.SavedInfo
import com.tetherlut.edit.session.Session
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class UploadPlannerTest {
    private fun photo(id: String, name: String = "$id.JPG", savedAt: Long? = null) = Photo(
        id = id, file = "$id.jpg", displayName = name, source = PhotoSource.CAMERA,
        captureTimeMs = 0, addedAtMs = 0,
        saved = savedAt?.let { SavedInfo("content://m/$id", "rk", it) },
    )

    private fun session(photos: List<Photo>, collages: List<Collage> = emptyList()) = Session(
        id = "s1", name = "S", createdAtMs = 0,
        photos = photos.associateBy { it.id }, collages = collages,
    )

    private fun st(folder: String? = "f", items: List<DriveItem> = emptyList(), shares: List<DriveShare> = emptyList()) =
        DriveSessionState("s1", folder, 0, items.associateBy { it.key }, shares)

    @Test
    fun freshSessionEnsuresFolderThenUploadsSavedInOrder() {
        val s = session(listOf(photo("a", "DSC1.JPG", 20), photo("b", "DSC2.JPG", 10), photo("c")))
        val jobs = UploadPlanner.plan(s, null, 1000)
        assertEquals(
            listOf(
                DriveJob.EnsureFolder("s1"),
                DriveJob.Upload("s1", "p:b", "content://m/b", "DSC2_TL.jpg", 10, null),
                DriveJob.Upload("s1", "p:a", "content://m/a", "DSC1_TL.jpg", 20, null),
            ),
            jobs,
        )
    }

    @Test
    fun equalSavedAtTiesByKey() {
        val s = session(listOf(photo("b", savedAt = 5), photo("a", savedAt = 5)))
        val keys = UploadPlanner.plan(s, st(), 0).map { (it as DriveJob.Upload).key }
        assertEquals(listOf("p:a", "p:b"), keys)
    }

    @Test
    fun existingFolderSkipsEnsure() {
        val jobs = UploadPlanner.plan(session(listOf(photo("a", savedAt = 1))), st(), 0)
        assertEquals(1, jobs.size)
        assertEquals(true, jobs[0] is DriveJob.Upload)
    }

    @Test
    fun resavedUploadedPhotoReplaces() {
        val state = st(items = listOf(DriveItem("p:a", driveId = "d1", uploadedSavedAtMs = 100)))
        val jobs = UploadPlanner.plan(session(listOf(photo("a", savedAt = 200))), state, 0)
        assertEquals(listOf<DriveJob>(DriveJob.Upload("s1", "p:a", "content://m/a", "a_TL.jpg", 200, "d1")), jobs)
        assertEquals(emptyList(), UploadPlanner.plan(session(listOf(photo("a", savedAt = 100))), state, 0))
    }

    @Test
    fun failedOrBackingOffItemsSkipped() {
        val s = session(listOf(photo("a", savedAt = 1), photo("b", savedAt = 2), photo("c", savedAt = 3)))
        val state = st(items = listOf(
            DriveItem("p:a", failure = "x", failedSavedAtMs = 1),
            DriveItem("p:b", attempts = 1, nextAttemptAtMs = 500),
        ))
        val at500 = UploadPlanner.plan(s, state, 500).map { (it as DriveJob.Upload).key }
        assertEquals(listOf("p:b", "p:c"), at500)
        assertEquals(listOf("p:c"), UploadPlanner.plan(s, state, 499).map { (it as DriveJob.Upload).key })
    }

    @Test
    fun failedItemRetriesOnlyWhenResavedNewer() {
        val state = st(items = listOf(DriveItem("p:a", driveId = "d1", uploadedSavedAtMs = 50, failure = "x", failedSavedAtMs = 100)))
        assertEquals(emptyList(), UploadPlanner.plan(session(listOf(photo("a", savedAt = 100))), state, 0))
        val jobs = UploadPlanner.plan(session(listOf(photo("a", savedAt = 200))), state, 0)
        assertEquals(listOf<DriveJob>(DriveJob.Upload("s1", "p:a", "content://m/a", "a_TL.jpg", 200, "d1")), jobs)
    }

    @Test
    fun noCopyWhileNewerVersionPending() {
        val state = st(
            items = listOf(DriveItem("p:a", driveId = "d1", uploadedSavedAtMs = 100)),
            shares = listOf(DriveShare("sh", "fo", "l", 0, listOf("p:a"))),
        )
        val jobs = UploadPlanner.plan(session(listOf(photo("a", savedAt = 200))), state, 0)
        assertEquals(emptyList(), jobs.filterIsInstance<DriveJob.CopyToShare>())
    }

    @Test
    fun collageUsesCollageKeyAndName() {
        val c = Collage("k1", "t", createdAtMs = 0, saved = SavedInfo("content://m/k1", "rk", 7))
        val jobs = UploadPlanner.plan(session(emptyList(), listOf(c)), st(), 0)
        assertEquals(listOf<DriveJob>(DriveJob.Upload("s1", "c:k1", "content://m/k1", "TetherLUT_k1.jpg", 7, null)), jobs)
    }

    @Test
    fun copiesOnlyUploadedCurrentAndNotYetCopied() {
        val s = session(listOf(photo("a", savedAt = 100), photo("b", savedAt = 100), photo("c", savedAt = 300), photo("d", savedAt = 100)))
        val items = listOf(
            DriveItem("p:a", driveId = "da", uploadedSavedAtMs = 100),
            DriveItem("p:b", driveId = "db", uploadedSavedAtMs = 100),
            DriveItem("p:c", driveId = "dc", uploadedSavedAtMs = 200),
            DriveItem("p:d", driveId = "dd", uploadedSavedAtMs = 100),
        )
        val share = DriveShare("sh", "fo", "link", 0, listOf("p:a", "p:b", "p:c", "p:z"), copied = setOf("p:b"))
        val copies = UploadPlanner.plan(s, st(items = items, shares = listOf(share)), 0).filterIsInstance<DriveJob.CopyToShare>()
        assertEquals(listOf(DriveJob.CopyToShare("s1", "sh", "p:a", "da")), copies)
    }

    private fun uploadKeys(jobs: List<DriveJob>) = jobs.filterIsInstance<DriveJob.Upload>().map { it.key }

    @Test
    fun deletedSessionWithoutNewWorkHasNoJobs() {
        val items = listOf(DriveItem("p:a", driveId = null, uploadedSavedAtMs = 1))
        val state = st(folder = null, items = items).copy(deleted = true)
        assertEquals(emptyList(), UploadPlanner.plan(session(listOf(photo("a", savedAt = 1))), state, 0))
    }

    @Test
    fun deletedSessionRecreatesFolderForNewSave() {
        val items = listOf(DriveItem("p:a", driveId = null, uploadedSavedAtMs = 1))
        val state = st(folder = null, items = items).copy(deleted = true)
        val jobs = UploadPlanner.plan(session(listOf(photo("a", savedAt = 1), photo("b", savedAt = 9))), state, 0)
        assertEquals(listOf<DriveJob>(DriveJob.EnsureFolder("s1")), jobs.take(1))
        assertEquals(listOf("p:b"), uploadKeys(jobs))
    }

    @Test
    fun autoUploadOffUploadsOnlyShareKeys() {
        val s = session(listOf(photo("a", savedAt = 10), photo("b", savedAt = 20)))
        val share = DriveShare("sh", "fo", "l", 0, listOf("p:b"))
        assertEquals(emptyList(), UploadPlanner.plan(s, st(), 0, autoUpload = false))
        val jobs = UploadPlanner.plan(s, st(shares = listOf(share)), 0, autoUpload = false)
        assertEquals(listOf("p:b"), uploadKeys(jobs))
    }

    @Test
    fun forcedShareKeyUploadsAgainAfterExpiredFolderWasCleaned() {
        val items = listOf(DriveItem("p:a", driveId = null, uploadedSavedAtMs = 10))
        val share = DriveShare("sh", "fo", "l", 0, listOf("p:a"))
        val state = st(folder = null, items = items, shares = listOf(share)).copy(deleted = true)
        val jobs = UploadPlanner.plan(session(listOf(photo("a", savedAt = 10))), state, 0, autoUpload = false)
        assertEquals(listOf<DriveJob>(DriveJob.EnsureFolder("s1")), jobs.take(1))
        assertEquals(listOf("p:a"), uploadKeys(jobs))
    }

    @Test
    fun windowSkipsOldSavesButKeepsShareKeys() {
        val s = session(listOf(photo("old", savedAt = 100), photo("edge", savedAt = 500), photo("new", savedAt = 900)))
        assertEquals(listOf("p:edge", "p:new"), uploadKeys(UploadPlanner.plan(s, st(), 0, windowStartMs = 500)))
        val share = DriveShare("sh", "fo", "l", 0, listOf("p:old"))
        val jobs = UploadPlanner.plan(s, st(shares = listOf(share)), 0, windowStartMs = 500)
        assertEquals(listOf("p:old", "p:edge", "p:new"), uploadKeys(jobs))
    }

    private fun withVideo(s: Session, savedAt: Long) = s.copy(
        videos = listOf(
            com.tetherlut.edit.session.VideoClip(
                "v1", 0, "Lan_video_20261213_101500.mp4", 15_000, com.tetherlut.edit.video.VideoStyle.NHE_NHANG,
                listOf("p:a"), withMusic = false, withLogo = false, saved = SavedInfo("content://v/v1", "rk", savedAt),
            ),
        ),
    )

    @Test
    fun savedVideoUploadsWithItsFileName() {
        val s = withVideo(session(emptyList()), 10)
        val jobs = UploadPlanner.plan(s, null, 1000)
        assertEquals(
            DriveJob.Upload("s1", "v:v1", "content://v/v1", "Lan_video_20261213_101500.mp4", 10, null),
            jobs.filterIsInstance<DriveJob.Upload>().single(),
        )
    }

    @Test
    fun videoWithAutoUploadOffUploadsOnlyInUnfinishedShare() {
        val s = withVideo(session(emptyList()), 10)
        assertEquals(emptyList(), UploadPlanner.plan(s, st(), 0, autoUpload = false))
        val share = DriveShare("sh", "fo", "l", 0, listOf("v:v1"))
        val jobs = UploadPlanner.plan(s, st(shares = listOf(share)), 0, autoUpload = false)
        assertEquals(listOf("v:v1"), uploadKeys(jobs))
    }
}
