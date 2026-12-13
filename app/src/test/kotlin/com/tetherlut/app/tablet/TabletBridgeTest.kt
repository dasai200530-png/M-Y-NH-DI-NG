package com.tetherlut.app.tablet

import com.tetherlut.app.drive.DriveStatus
import com.tetherlut.edit.drive.DriveError
import com.tetherlut.edit.drive.DriveShare
import com.tetherlut.edit.quality.QualityFlag
import com.tetherlut.edit.session.Collage
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.PhotoSource
import com.tetherlut.edit.session.SavedInfo
import com.tetherlut.edit.session.Scene
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.tablet.ShareState
import com.tetherlut.edit.tablet.TabletHub
import com.tetherlut.edit.tablet.TabletShareResult
import java.io.IOException
import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TabletBridgeTest {
    private lateinit var scope: CoroutineScope
    private lateinit var hub: TabletHub
    private lateinit var bridge: TabletBridge

    private val activeId = MutableStateFlow<String?>("s1")
    private val sessions = HashMap<String, MutableStateFlow<Session?>>()
    private val flags = HashMap<String, MutableStateFlow<Map<String, Set<QualityFlag>>>>()
    private val settings = MutableStateFlow(TabletSettings())
    private val driveStatus = MutableStateFlow(DriveStatus())
    private val online = MutableStateFlow(true)
    private val signedIn = MutableStateFlow(true)
    private val shareMap = HashMap<String, List<DriveShare>>()
    private val warmCalls = Collections.synchronizedList(ArrayList<Pair<String, List<String>>>())
    private val retainCalls = Collections.synchronizedList(ArrayList<String?>())
    private val notices = Collections.synchronizedList(ArrayList<String>())
    private val driveCalls = Collections.synchronizedList(ArrayList<List<String>>())
    private var driveBehavior: suspend (String, List<String>) -> DriveShare = { _, keys -> share("f1", keys) }

    private fun saved(at: Long) = SavedInfo("content://media/$at", "rk", at)

    private fun photo(id: String, at: Long) = Photo(
        id = id,
        file = "originals/$id.jpg",
        displayName = "$id.jpg",
        source = PhotoSource.LIBRARY,
        captureTimeMs = at,
        addedAtMs = at,
        saved = saved(at),
    )

    private fun session(id: String, photos: List<Photo>, collages: List<Collage> = emptyList()) = Session(
        id = id,
        name = id,
        createdAtMs = 1,
        scenes = listOf(Scene("sc", "Cảnh", photoIds = photos.map { it.id })),
        photos = photos.associateBy { it.id },
        collages = collages,
    )

    private fun collage(id: String, at: Long) = Collage(id = id, templateId = "t", createdAtMs = at, saved = saved(at))

    private fun share(id: String, keys: List<String>, copied: Set<String> = emptySet()) =
        DriveShare(id, "folder-$id", "https://drive.example/$id", 1_000, keys, copied)

    private fun s1(): Session = session("s1", listOf(photo("a", 5), photo("b", 6)), listOf(collage("x", 7)))

    @Before fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        sessions["s1"] = MutableStateFlow(s1())
        sessions["s2"] = MutableStateFlow(session("s2", listOf(photo("z", 3))))
        flags["s1"] = MutableStateFlow(mapOf("b" to setOf(QualityFlag.BLURRY)))
        bridge = TabletBridge(
            scope = scope,
            activeId = activeId,
            sessionOf = { id -> sessions.getOrPut(id) { MutableStateFlow(null) } },
            flagsOf = { id -> flags.getOrPut(id) { MutableStateFlow(emptyMap()) } },
            settings = settings,
            driveStatus = driveStatus,
            shares = { id -> shareMap[id].orEmpty() },
            online = online,
            signedIn = signedIn,
            createDriveShare = { id, keys ->
                driveCalls += keys
                driveBehavior(id, keys)
            },
            retentionDays = { 7 },
            warm = { sid, items -> warmCalls += sid to items.map { it.first } },
            retainOnly = { retainCalls += it },
            notify = { notices += it },
            log = {},
        )
        hub = TabletHub(scope, bridge::createShare) {}
        bridge.start(hub)
    }

    @After fun tearDown() { scope.cancel() }

    private fun await(what: String, cond: () -> Boolean) = runBlocking {
        val deadline = System.currentTimeMillis() + 5_000
        while (!cond()) {
            if (System.currentTimeMillis() > deadline) throw AssertionError("Hết giờ chờ: $what")
            delay(10)
        }
    }

    private fun keys() = hub.snapshot.value.items.map { it.key }

    @Test fun `chi hien anh da luu va an anh hong theo cai dat`() {
        await("items") { keys() == listOf("p:a", "c:x") }
        settings.value = TabletSettings(hideFlagged = false)
        await("hien het") { keys() == listOf("p:a", "p:b", "c:x") }
    }

    @Test fun `doi buoi lam trong man khach ngay`() {
        await("items") { keys() == listOf("p:a", "c:x") }
        hub.onClientMessage("""{"type":"select","sessionId":"s1","keys":["p:a"]}""")
        assertEquals(listOf("p:a"), hub.snapshot.value.selected)

        activeId.value = "s2"
        await("s2") { hub.snapshot.value.sessionId == "s2" }
        assertTrue(hub.snapshot.value.selected.isEmpty())
        await("retain s2") { retainCalls.contains("s2") }

        activeId.value = null
        await("null") { hub.snapshot.value.sessionId == null }
        assertTrue(hub.snapshot.value.items.isEmpty())
    }

    @Test fun `luu lai anh chi dung lai xem truoc cua anh do`() {
        await("warm lan dau") { warmCalls.isNotEmpty() }
        assertEquals("s1" to listOf("p:a", "c:x"), warmCalls[0])

        sessions["s1"]!!.value = session("s1", listOf(photo("a", 9), photo("b", 6)), listOf(collage("x", 7)))
        await("v=9") { hub.snapshot.value.items.firstOrNull { it.key == "p:a" }?.v == 9L }
        await("warm lan 2") { warmCalls.size >= 2 }
        assertEquals("s1" to listOf("p:a"), warmCalls[1])
    }

    @Test fun `tao QR chua dang nhap hoac khong mang thi khong goi Drive`() = runBlocking {
        signedIn.value = false
        assertEquals(TabletShareResult.Failed("Chưa đăng nhập Google Drive"), bridge.createShare("s1", listOf("p:a")))
        signedIn.value = true
        online.value = false
        assertEquals(TabletShareResult.Failed("Không có mạng"), bridge.createShare("s1", listOf("p:a")))
        assertTrue(driveCalls.isEmpty())
        assertTrue(notices.isEmpty())
    }

    @Test fun `tao QR thanh cong bao tho dung mot lan`() = runBlocking {
        val r = bridge.createShare("s1", listOf("p:a", "c:x"))
        assertEquals(TabletShareResult.Ready("f1", 2, 7), r)
        assertEquals(listOf("Khách lấy 2 ảnh – QR đang hiện trên máy tính bảng"), notices.toList())
    }

    @Test fun `tao QR loi dang nhap va loi mang`() = runBlocking {
        driveBehavior = { _, _ -> throw DriveError.NeedsSignIn() }
        assertEquals(
            TabletShareResult.Failed("Cần đăng nhập lại Google Drive trên điện thoại"),
            bridge.createShare("s1", listOf("p:a")),
        )
        driveBehavior = { _, _ -> throw IOException("x") }
        assertEquals(
            TabletShareResult.Failed("Không tạo được mã QR, thử lại"),
            bridge.createShare("s1", listOf("p:a")),
        )
        assertTrue(notices.isEmpty())
    }

    @Test fun `tien do sao chep cap nhat cho share dang hien`() {
        await("items") { keys() == listOf("p:a", "c:x") }
        shareMap["s1"] = listOf(share("f1", listOf("p:a", "c:x")))
        hub.onClientMessage("""{"type":"select","sessionId":"s1","keys":["p:a","c:x"]}""")
        hub.onClientMessage("""{"type":"take","sessionId":"s1"}""")
        await("ready") { hub.snapshot.value.share?.state == ShareState.READY }

        shareMap["s1"] = listOf(share("f1", listOf("p:a", "c:x"), copied = setOf("p:a")))
        driveStatus.value = driveStatus.value.copy(revision = driveStatus.value.revision + 1)
        await("1/2") { hub.snapshot.value.share?.copied == 1 }
        assertEquals(2, hub.snapshot.value.share?.total)
    }

    @Test fun `shareLink va saved`() {
        await("items") { keys() == listOf("p:a", "c:x") }
        shareMap["s1"] = listOf(share("f1", listOf("p:a")))
        assertEquals("https://drive.example/f1", bridge.shareLink("f1"))
        assertNull(bridge.shareLink("f9"))
        assertEquals(saved(7), bridge.saved("s1", "c:x"))
        assertEquals(saved(5), bridge.saved("s1", "p:a"))
        assertNull(bridge.saved("s1", "p:b"))
        assertNull(bridge.saved("s2", "p:a"))
        assertNotNull(bridge.saved("s1", "p:a"))
    }
}
