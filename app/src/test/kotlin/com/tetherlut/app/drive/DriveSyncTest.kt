package com.tetherlut.app.drive

import com.tetherlut.edit.drive.DriveApi
import com.tetherlut.edit.drive.DriveBody
import com.tetherlut.edit.drive.DriveRequest
import com.tetherlut.edit.drive.DriveItem
import com.tetherlut.edit.drive.DriveResponse
import com.tetherlut.edit.drive.DriveSessionState
import com.tetherlut.edit.drive.DriveShare
import com.tetherlut.edit.drive.DriveStateStore
import com.tetherlut.edit.drive.DriveTransport
import com.tetherlut.edit.drive.TokenSource
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.PhotoSource
import com.tetherlut.edit.session.SavedInfo
import com.tetherlut.edit.session.Session
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DriveSyncTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private class FakeDrive : DriveTransport {
        val requests = CopyOnWriteArrayList<String>()
        var hook: (DriveRequest) -> DriveResponse? = { null }
        private var n = 0

        fun count(prefix: String) = requests.count { it.startsWith(prefix) }

        override suspend fun execute(req: DriveRequest, timeoutMs: Int): DriveResponse {
            check(req.headers["Authorization"] == "Bearer tok-SECRET")
            val path = req.url.substringAfter("googleapis.com").substringAfter("v3")
            requests += "${req.method} ${path.substringBefore('?')}${if ("uploadType=resumable" in req.url) " [resumable]" else ""}"
            hook(req)?.let { return it }
            n++
            return when {
                req.url.startsWith("https://upload.example/") -> DriveResponse(200, emptyMap(), """{"id":"u$n"}""")
                "uploadType=resumable" in req.url -> DriveResponse(200, mapOf("Location" to "https://upload.example/s$n"), "{}")
                req.method == "GET" -> DriveResponse(200, emptyMap(), """{"id":"x","trashed":false}""")
                req.method == "DELETE" -> DriveResponse(204, emptyMap(), "")
                req.url.contains("/permissions") -> DriveResponse(200, emptyMap(), "{}")
                else -> DriveResponse(200, emptyMap(), """{"id":"f$n"}""")
            }
        }
    }

    private lateinit var drive: FakeDrive
    private lateinit var store: DriveStateStore
    private lateinit var scope: CoroutineScope
    private val logs = CopyOnWriteArrayList<String>()
    private val online = MutableStateFlow(true)
    private val signedIn = MutableStateFlow(true)
    // Small enough that every test photo (savedAt in the thousands) is inside the 7-day auto-upload window.
    private var clock = 100_000_000L
    private var sessions: List<Session> = emptyList()
    private var missing: Set<String> = emptySet()
    private var currentSettings = DriveSettings()
    private val needsReauth = MutableStateFlow(false)
    private var reauthMarks = 0
    private var readyHook: suspend () -> Unit = {}
    private lateinit var sync: DriveSync

    /** Stands in for DriveAuth: a persisted "needs re-login" flips signedIn off and needsReauth on. */
    private val markNeedsReauth: suspend () -> Unit = {
        reauthMarks++
        signedIn.value = false
        needsReauth.value = true
    }

    private fun build(debounceMs: Long = 3_600_000L, settingsFlow: MutableStateFlow<DriveSettings>? = null) = DriveSync(
        scope = scope,
        api = DriveApi(drive, TokenSource { "tok-SECRET" }),
        store = store,
        sessions = { sessions },
        bodyFor = { uri -> if (uri in missing) null else DriveBody("image/jpeg", 4) { ByteArrayInputStream(ByteArray(4)) } },
        online = online,
        signedIn = signedIn,
        settings = { currentSettings },
        now = { clock },
        log = { logs += it },
        debounceMs = debounceMs,
        needsReauth = needsReauth,
        markNeedsReauth = markNeedsReauth,
        awaitReady = { readyHook() },
        settingsFlow = settingsFlow,
    )

    @Before
    fun setUp() {
        drive = FakeDrive()
        store = DriveStateStore(tmp.newFolder("state"))
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        sync = build()
    }

    @After
    fun tearDown() {
        scope.cancel()
        assertTrue("log leaked token", logs.none { "tok-SECRET" in it })
    }

    private fun photo(id: String, savedAt: Long?) = Photo(
        id = id, file = "$id.jpg", displayName = "$id.jpg", source = PhotoSource.LIBRARY, captureTimeMs = 0, addedAtMs = 0,
        saved = savedAt?.let { SavedInfo("content://media/$id", "rk", it) },
    )

    private fun session(vararg photos: Photo) =
        Session(id = "s1", name = "Tiệc: 1/2", createdAtMs = 1_700_000_000_000L, photos = photos.associateBy { it.id })

    private fun run() = runBlocking { sync.runOnce() }

    private fun item(key: String) = store.load("s1")!!.items[key]

    @Test
    fun uploadsAllSavedPhotosThenIsQuiet() {
        sessions = listOf(session(photo("1", 1000), photo("2", 2000)))
        val out = run()
        assertEquals(SyncOutcome.Done(3), out)
        assertEquals(2, drive.count("POST /files [resumable]"))
        // root + session folder: the only non-resumable POST /files calls
        assertEquals(2, drive.count("POST /files") - drive.count("POST /files [resumable]"))
        val st = store.load("s1")!!
        assertNotNull(st.folderId)
        assertNotNull(item("p:1")!!.driveId)
        assertEquals(2000, item("p:2")!!.uploadedSavedAtMs)
        assertEquals(ItemUpload.Done, sync.itemStatus("s1", "p:1"))
        val before = drive.requests.size
        assertEquals(SyncOutcome.Idle, run())
        assertEquals(before, drive.requests.size)
    }

    @Test
    fun rootFolderCreatedOnceForAllSessions() {
        val a = session(photo("1", 1000))
        val b = a.copy(id = "s2", photos = mapOf("9" to photo("9", 1500)))
        sessions = listOf(a, b)
        run()
        assertEquals(3, drive.count("POST /files") - drive.count("POST /files [resumable]"))
    }

    @Test
    fun resaveReplacesContentWithoutNewUpload() {
        sessions = listOf(session(photo("1", 1000)))
        run()
        val driveId = item("p:1")!!.driveId
        val uploadsBefore = drive.count("POST /files [resumable]")
        sessions = listOf(session(photo("1", 5000)))
        run()
        assertEquals(1, drive.count("PATCH /files/$driveId [resumable]"))
        assertEquals(uploadsBefore, drive.count("POST /files [resumable]"))
        assertEquals(driveId, item("p:1")!!.driveId)
        assertEquals(5000, item("p:1")!!.uploadedSavedAtMs)
    }

    @Test
    fun networkErrorOnSecondPhotoBacksOff() {
        sessions = listOf(session(photo("1", 1000), photo("2", 2000)))
        var puts = 0
        drive.hook = { req -> if (req.method == "PUT" && ++puts == 2) throw IOException("boom tok-SECRET") else null }
        run()
        assertNotNull(item("p:1")!!.driveId)
        val two = item("p:2")!!
        assertEquals(1, two.attempts)
        assertEquals(clock + 30_000, two.nextAttemptAtMs)
        assertNull(two.failure)
        assertEquals(ItemUpload.Pending, sync.itemStatus("s1", "p:2"))
        assertTrue(sync.hasPending())
        // still in backoff: nothing is retried
        val before = drive.requests.size
        run()
        assertEquals(before, drive.requests.size)
        clock += 30_001
        run()
        assertNotNull(item("p:2")!!.driveId)
        assertNull(item("p:2")!!.failure)
    }

    @Test
    fun quotaFullPausesWholePass() {
        sessions = listOf(session(photo("1", 1000), photo("2", 2000)))
        drive.hook = { req ->
            if (req.url.contains("uploadType=resumable")) {
                DriveResponse(403, emptyMap(), """{"error":{"errors":[{"reason":"storageQuotaExceeded"}]}}""")
            } else {
                null
            }
        }
        val out = run()
        assertTrue(out is SyncOutcome.Paused)
        assertEquals("Drive đã đầy – giải phóng dung lượng rồi thử lại", (out as SyncOutcome.Paused).reasonVi)
        assertEquals(1, drive.count("POST /files [resumable]"))
        assertEquals(out.reasonVi, sync.status.value.pausedReason)
    }

    @Test
    fun deletedPhotoFailsOnlyThatItem() {
        sessions = listOf(session(photo("1", 1000), photo("2", 2000)))
        missing = setOf("content://media/1")
        run()
        assertEquals(ItemUpload.Failed("Ảnh đã bị xóa khỏi thư viện"), sync.itemStatus("s1", "p:1"))
        assertEquals(1000, item("p:1")!!.failedSavedAtMs)
        assertEquals(ItemUpload.Done, sync.itemStatus("s1", "p:2"))
        // a failed item is not retried until saved again or retried by the user
        val before = drive.requests.size
        run()
        assertEquals(before, drive.requests.size)
        missing = emptySet()
        runBlocking { sync.retry("s1", "p:1") }
        run()
        assertEquals(ItemUpload.Done, sync.itemStatus("s1", "p:1"))
    }

    @Test
    fun shareCopiesUploadedItemsThenTheRest() {
        sessions = listOf(session(photo("1", 1000), photo("2", null)))
        run()
        val share = runBlocking { sync.createShare("s1", listOf("p:1", "p:2")) }
        assertTrue(share.link.endsWith(share.folderId))
        assertEquals(1, drive.count("POST /files/${share.folderId}/permissions"))
        run()
        assertEquals(setOf("p:1"), store.load("s1")!!.shares.single().copied)
        assertEquals(1, drive.requests.count { it.endsWith("/copy") })
        sessions = listOf(session(photo("1", 1000), photo("2", 2000)))
        run()
        assertEquals(setOf("p:1", "p:2"), store.load("s1")!!.shares.single().copied)
        assertEquals(2, drive.requests.count { it.endsWith("/copy") })
    }

    @Test
    fun nonRetryableCopyErrorDropsKeyWithoutLooping() {
        sessions = listOf(session(photo("1", 1000)))
        run()
        runBlocking { sync.createShare("s1", listOf("p:1")) }
        drive.hook = { req -> if (req.url.endsWith("/copy?fields=id")) DriveResponse(403, emptyMap(), "{}") else null }
        run()
        assertEquals(1, drive.requests.count { it.endsWith("/copy") })
        assertTrue(store.load("s1")!!.shares.single().copied.isEmpty())
        assertTrue(sync.status.value.failedKeys.containsKey("s1:p:1"))
        run()
        assertEquals(1, drive.requests.count { it.endsWith("/copy") })
    }

    @Test
    fun cleanupDeletesExpiredSharesOnly() {
        val day = 86_400_000L
        store.save(
            DriveSessionState(
                sessionId = "s1",
                folderId = "folder",
                createdAtMs = clock,
                shares = listOf(
                    DriveShare("old", "oldFolder", "l", clock - 8 * day, listOf("p:1")),
                    DriveShare("new", "newFolder", "l", clock - day, listOf("p:1")),
                ),
            ),
        )
        val n = runBlocking { sync.cleanup() }
        assertEquals(1, n)
        assertEquals(1, drive.count("DELETE /files/oldFolder"))
        assertEquals(0, drive.count("DELETE /files/newFolder"))
        assertEquals(listOf("new"), store.load("s1")!!.shares.map { it.id })
    }

    @Test
    fun cleanupDeletesExpiredSessionFolderAndMarksDeleted() {
        val day = 86_400_000L
        val uploaded = DriveItem("p:1", driveId = "d1", uploadedSavedAtMs = 1000)
        store.save(DriveSessionState("s1", folderId = "folder", createdAtMs = clock - 9 * day, items = mapOf("p:1" to uploaded)))
        sessions = listOf(session(photo("1", 1000)))
        runBlocking { sync.cleanup() }
        assertEquals(1, drive.count("DELETE /files/folder"))
        assertTrue(store.load("s1")!!.deleted)
        assertNull(item("p:1")!!.driveId)
        assertEquals(ItemUpload.NotQueued, sync.itemStatus("s1", "p:1"))
        run()
        // already-uploaded photos are not pushed again just because their folder expired
        assertEquals(0, drive.count("POST /files [resumable]"))
    }

    @Test
    fun deletedSessionFolderIsRecreatedForNewSaveAndNotCleanedAgainAtOnce() {
        val day = 86_400_000L
        val uploaded = DriveItem("p:1", driveId = "d1", uploadedSavedAtMs = 1000)
        store.save(DriveSessionState("s1", folderId = "folder", createdAtMs = clock - 9 * day, items = mapOf("p:1" to uploaded)))
        sessions = listOf(session(photo("1", 1000)))
        runBlocking { sync.cleanup() }
        sessions = listOf(session(photo("1", 1000), photo("2", 5000)))
        run()
        val st = store.load("s1")!!
        assertFalse(st.deleted)
        assertNotNull(st.folderId)
        assertEquals(clock, st.createdAtMs)
        assertEquals(ItemUpload.Done, sync.itemStatus("s1", "p:2"))
        assertEquals(1, drive.count("POST /files [resumable]"))
        assertEquals(0, runBlocking { sync.cleanup() })
    }

    @Test
    fun missingSessionFolderIsRecreatedOnUploadNotFound() {
        sessions = listOf(session(photo("1", 1000)))
        run()
        val folder = store.load("s1")!!.folderId!!
        sessions = listOf(session(photo("1", 1000), photo("2", 2000)))
        var failOnce = true
        drive.hook = { req ->
            if (failOnce && req.method == "POST" && req.url.contains("uploadType=resumable")) {
                failOnce = false
                DriveResponse(404, emptyMap(), "{}")
            } else {
                null
            }
        }
        run()
        assertNotNull(store.load("s1")!!.folderId)
        assertTrue(store.load("s1")!!.folderId != folder)
        assertEquals(ItemUpload.Done, sync.itemStatus("s1", "p:2"))
        assertEquals(ItemUpload.Done, sync.itemStatus("s1", "p:1"))
    }

    @Test
    fun persistentUnauthorizedMarksNeedsReauthAndStaysUntilSignIn() {
        sessions = listOf(session(photo("1", 1000)))
        drive.hook = { DriveResponse(401, emptyMap(), "{}") }
        val out = run()
        assertEquals(SyncOutcome.Paused(DriveSync.SIGN_IN_REASON), out)
        assertEquals(1, reauthMarks)
        assertTrue(needsReauth.value)
        assertFalse(signedIn.value)
        assertEquals(ItemUpload.NotQueued, sync.itemStatus("s1", "p:1"))
        // a later pass is a quiet no-op and must not clear the persisted flag
        val before = drive.requests.size
        assertEquals(SyncOutcome.Idle, run())
        assertEquals(before, drive.requests.size)
        assertTrue(needsReauth.value)
        assertEquals(1, reauthMarks)
        assertTrue(logs.none { "tok-SECRET" in it })
    }

    @Test
    fun cleanupReportsNeedsSignInToo() {
        store.save(DriveSessionState("s1", folderId = "f", createdAtMs = clock, shares = listOf(DriveShare("a", "af", "l", clock - 8 * 86_400_000L, listOf("p:1")))))
        drive.hook = { DriveResponse(401, emptyMap(), "{}") }
        runBlocking { sync.cleanup() }
        assertEquals(1, reauthMarks)
    }

    @Test
    fun shareItemsUploadAndCopyEvenWhenAutoUploadIsOff() {
        currentSettings = DriveSettings(uploadOnSave = false)
        sessions = listOf(session(photo("1", 1000), photo("2", 2000)))
        assertEquals(SyncOutcome.Idle, run())
        assertTrue(drive.requests.isEmpty())
        assertEquals(ItemUpload.NotQueued, sync.itemStatus("s1", "p:1"))
        val share = runBlocking { sync.createShare("s1", listOf("p:2")) }
        assertEquals(ItemUpload.Pending, sync.itemStatus("s1", "p:2"))
        run()
        assertEquals(1, drive.count("POST /files [resumable]"))
        assertEquals(setOf("p:2"), store.load("s1")!!.shares.single { it.id == share.id }.copied)
        assertEquals(ItemUpload.NotQueued, sync.itemStatus("s1", "p:1"))
    }

    @Test
    fun turningAutoUploadOnKicksTheSync() {
        currentSettings = DriveSettings(uploadOnSave = false)
        val flow = MutableStateFlow(currentSettings)
        sync = build(debounceMs = 0L, settingsFlow = flow)
        sessions = listOf(session(photo("1", 1000)))
        sync.start()
        waitFor { sync.status.value.loaded }
        assertTrue(drive.requests.isEmpty())
        currentSettings = DriveSettings(uploadOnSave = true)
        flow.value = currentSettings
        waitFor { store.load("s1")?.items?.get("p:1")?.driveId != null }
    }

    @Test
    fun autoUploadSkipsSessionsOlderThanRetentionButNotShareKeys() {
        clock = 1_000_000_000L
        val day = 86_400_000L
        sessions = listOf(session(photo("old", clock - 30 * day), photo("fresh", clock - 1000)))
        run()
        assertEquals(1, drive.count("POST /files [resumable]"))
        assertEquals(ItemUpload.NotQueued, sync.itemStatus("s1", "p:old"))
        assertEquals(ItemUpload.Done, sync.itemStatus("s1", "p:fresh"))
        val share = runBlocking { sync.createShare("s1", listOf("p:old")) }
        assertEquals(ItemUpload.Pending, sync.itemStatus("s1", "p:old"))
        run()
        assertEquals(2, drive.count("POST /files [resumable]"))
        assertEquals(setOf("p:old"), store.load("s1")!!.shares.single { it.id == share.id }.copied)
    }

    @Test
    fun cleanupWaitsForAuthStateToLoad() {
        val day = 86_400_000L
        store.save(
            DriveSessionState("s1", folderId = "folder", createdAtMs = clock, shares = listOf(DriveShare("old", "oldFolder", "l", clock - 8 * day, listOf("p:1")))),
        )
        signedIn.value = false // the startup default before auth.json has loaded
        val gate = CompletableDeferred<Unit>()
        readyHook = {
            gate.await()
            signedIn.value = true
        }
        val job = scope.async { sync.cleanup() }
        assertFalse(job.isCompleted)
        assertTrue(drive.requests.isEmpty())
        gate.complete(Unit)
        assertEquals(1, runBlocking { job.await() })
        assertEquals(1, drive.count("DELETE /files/oldFolder"))
    }

    @Test
    fun cleanupStillSkipsWhenLoadedAndSignedOut() {
        store.save(DriveSessionState("s1", folderId = "f", createdAtMs = clock - 99 * 86_400_000L))
        signedIn.value = false
        assertEquals(0, runBlocking { sync.cleanup() })
        assertTrue(drive.requests.isEmpty())
    }

    @Test
    fun shareProblemExplainsWhyAShareCannotFill() {
        sessions = listOf(session(photo("1", 1000), photo("2", 2000)))
        missing = setOf("content://media/2")
        run()
        val share = runBlocking { sync.createShare("s1", listOf("p:1", "p:2")) }
        run()
        assertEquals("Ảnh đã bị xóa khỏi thư viện", sync.shareProblem("s1", share.id))
        sessions = listOf(session(photo("1", 1000)))
        // p:2 gone from the session, p:1 copied
        assertEquals(DriveSync.NOT_IN_SESSION_REASON, sync.shareProblem("s1", share.id))
        needsReauth.value = true
        assertEquals(DriveSync.SIGN_IN_REASON, sync.shareProblem("s1", share.id))
        assertNull(sync.shareProblem("s1", "nope"))
    }

    @Test
    fun retryReturnsTrueAndKicks() {
        sessions = listOf(session(photo("1", 1000)))
        missing = setOf("content://media/1")
        run()
        missing = emptySet()
        assertTrue(runBlocking { sync.retry("s1", "p:1") })
        run()
        assertEquals(ItemUpload.Done, sync.itemStatus("s1", "p:1"))
    }

    private fun waitFor(timeoutMs: Long = 5_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!cond()) {
            check(System.currentTimeMillis() < end) { "timed out" }
            Thread.sleep(10)
        }
    }

    @Test
    fun offlineOrSignedOutMakesNoCalls() {
        sessions = listOf(session(photo("1", 1000)))
        online.value = false
        assertEquals(SyncOutcome.Idle, run())
        online.value = true
        signedIn.value = false
        assertEquals(SyncOutcome.Idle, run())
        assertTrue(drive.requests.isEmpty())
        assertFalse(store.load("s1") != null)
    }

    private fun clip(savedAt: Long) = com.tetherlut.edit.session.VideoClip(
        "v1", 0, "Lan_video_20261213_101500.mp4", 15_000, com.tetherlut.edit.video.VideoStyle.NHE_NHANG, listOf("p:1"),
        withMusic = false, withLogo = false, saved = SavedInfo("content://media/v1", "rk", savedAt),
    )

    @Test
    fun savedVideoUploadsAsMp4AndShareCopiesIt() {
        val starts = CopyOnWriteArrayList<String>()
        drive.hook = { req ->
            if ("uploadType=resumable" in req.url) starts += req.body!!.open().use { String(it.readBytes(), Charsets.UTF_8) }
            null
        }
        sessions = listOf(session(photo("1", null)).copy(videos = listOf(clip(1000))))
        run()
        assertEquals(1, drive.count("POST /files [resumable]"))
        assertTrue(starts.single().contains(".mp4\""))
        assertNotNull(item("v:v1")!!.driveId)
        assertEquals(ItemUpload.Done, sync.itemStatus("s1", "v:v1"))
        val share = runBlocking { sync.createShare("s1", listOf("v:v1")) }
        run()
        assertEquals(setOf("v:v1"), store.load("s1")!!.shares.single { it.id == share.id }.copied)
        assertEquals(1, drive.requests.count { it.endsWith("/copy") })
    }
}
