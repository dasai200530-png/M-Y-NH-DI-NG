package com.tetherlut.app.drive

import com.tetherlut.edit.drive.DriveApi
import com.tetherlut.edit.drive.DriveBody
import com.tetherlut.edit.drive.DriveRequest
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
    private var clock = 10_000_000_000L
    private var sessions: List<Session> = emptyList()
    private var missing: Set<String> = emptySet()
    private lateinit var sync: DriveSync

    @Before
    fun setUp() {
        drive = FakeDrive()
        store = DriveStateStore(tmp.newFolder("state"))
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val api = DriveApi(drive, TokenSource { "tok-SECRET" })
        sync = DriveSync(
            scope = scope,
            api = api,
            store = store,
            sessions = { sessions },
            bodyFor = { uri -> if (uri in missing) null else DriveBody("image/jpeg", 4) { ByteArrayInputStream(ByteArray(4)) } },
            online = online,
            signedIn = signedIn,
            settings = { DriveSettings() },
            now = { clock },
            log = { logs += it },
            debounceMs = 3_600_000L,
        )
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
        sync.retry("s1", "p:1")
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
        store.save(DriveSessionState("s1", folderId = "folder", createdAtMs = clock - 9 * day))
        sessions = listOf(session(photo("1", 1000)))
        runBlocking { sync.cleanup() }
        assertEquals(1, drive.count("DELETE /files/folder"))
        assertTrue(store.load("s1")!!.deleted)
        run()
        assertEquals(0, drive.count("POST /files [resumable]"))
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
}
