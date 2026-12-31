package com.tetherlut.app.drive

import com.tetherlut.app.media.ExportNaming
import com.tetherlut.edit.drive.CleanupRules
import com.tetherlut.edit.drive.DriveApi
import com.tetherlut.edit.drive.DriveBody
import com.tetherlut.edit.drive.DriveError
import com.tetherlut.edit.drive.DriveItem
import com.tetherlut.edit.drive.DriveJob
import com.tetherlut.edit.drive.DriveRoot
import com.tetherlut.edit.drive.DriveSessionState
import com.tetherlut.edit.drive.DriveShare
import com.tetherlut.edit.drive.DriveStateStore
import com.tetherlut.edit.drive.RetryPolicy
import com.tetherlut.edit.drive.UploadPlanner
import com.tetherlut.edit.session.Session
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface SyncOutcome {
    data object Idle : SyncOutcome

    data class Done(val n: Int) : SyncOutcome

    data class Paused(val reasonVi: String) : SyncOutcome
}

sealed interface ItemUpload {
    data object NotQueued : ItemUpload

    data object Pending : ItemUpload

    data object Done : ItemUpload

    data class Failed(val reasonVi: String) : ItemUpload
}

/** [failedKeys]: `"<sessionId>:<key>"` → lý do; [revision] tăng mỗi khi trạng thái Drive đổi (để giao diện vẽ lại). */
data class DriveStatus(
    val pending: Int = 0,
    val uploading: String? = null,
    val pausedReason: String? = null,
    val failedKeys: Map<String, String> = emptyMap(),
    val revision: Int = 0,
    /** Đã nạp trạng thái Drive từ đĩa (trước đó bộ nhớ đệm còn trống). */
    val loaded: Boolean = false,
)

/**
 * Đồng bộ ảnh đã Lưu lên Drive bằng cách đối chiếu [sessions] với trạng thái đã lưu ([UploadPlanner]).
 * Mỗi việc xong là lưu trạng thái ngay; sau mỗi việc lập kế hoạch lại. Lỗi nền không làm sập app và log không
 * bao giờ chứa token (chỉ tên lớp lỗi và mã HTTP).
 *
 * Các hàm giao diện gọi được từ luồng chính ([itemStatus], [shares], [shareProblem], [status]) chỉ đọc bộ nhớ đệm;
 * mọi truy cập đĩa nằm trong [start], vòng đồng bộ, [createShare], [retry] và [cleanup] (đều chạy ngoài Main).
 */
class DriveSync(
    private val scope: CoroutineScope,
    private val api: DriveApi,
    private val store: DriveStateStore,
    private val sessions: () -> List<Session>,
    private val bodyFor: (uri: String) -> DriveBody?,
    private val online: StateFlow<Boolean>,
    private val signedIn: StateFlow<Boolean>,
    /** Cài đặt trong bộ nhớ (không đọc đĩa). */
    private val settings: () -> DriveSettings,
    private val now: () -> Long,
    private val log: (String) -> Unit,
    private val sessionsFlow: StateFlow<List<Session>>? = null,
    private val scheduleBackground: () -> Unit = {},
    private val debounceMs: Long = 1_000L,
    /** Cờ "cần đăng nhập lại" bền của DriveAuth: ở lại cho đến khi người dùng đăng nhập lại. */
    private val needsReauth: StateFlow<Boolean> = MutableStateFlow(false),
    /** Báo DriveAuth rằng 401 vẫn còn sau khi làm mới token (lưu bền). */
    private val markNeedsReauth: suspend () -> Unit = {},
    /** Chờ trạng thái đăng nhập và cài đặt nạp xong trước khi quyết định theo chúng (khởi động nguội). */
    private val awaitReady: suspend () -> Unit = {},
    /** Cài đặt trong bộ nhớ; bật "Tự tải lên khi Lưu" sẽ chạy đồng bộ. */
    private val settingsFlow: StateFlow<DriveSettings>? = null,
) {
    private val runMutex = Mutex()
    private val lock = Any()
    private val cache = ConcurrentHashMap<String, DriveSessionState>()
    private val droppedCopies = ConcurrentHashMap<String, String>()
    private val kickPending = AtomicBoolean(false)
    private val delayedKickPending = AtomicBoolean(false)

    private val _status = MutableStateFlow(DriveStatus())
    val status: StateFlow<DriveStatus> = _status.asStateFlow()

    private var uploading: String? = null

    @Volatile private var pausedReason: String? = null
    private var revision = 0

    @Volatile private var cacheLoaded = false

    /** Gọi một lần lúc khởi động app: nạp trạng thái và đăng ký các nguồn kích hoạt. */
    fun start() {
        scope.launch(Dispatchers.IO) {
            try {
                store.all().forEach { cache[it.sessionId] = it }
                cacheLoaded = true
                synchronized(lock) { publish() }
            } catch (e: Exception) {
                log("Drive: không nạp được trạng thái: ${e.javaClass.simpleName}")
            }
        }
        scope.launch { online.filter { it }.collect { kick() } }
        scope.launch { signedIn.filter { it }.collect { kick() } }
        settingsFlow?.let { f ->
            scope.launch { f.map { it.uploadOnSave }.distinctUntilChanged().filter { it }.collect { kick() } }
            // Đổi cài đặt / cờ đăng nhập lại làm đổi nhãn ảnh và số chờ: phát lại trạng thái để giao diện vẽ lại.
            scope.launch { f.collect { synchronized(lock) { publish() } } }
        }
        scope.launch { needsReauth.collect { synchronized(lock) { publish() } } }
        sessionsFlow?.let { flow ->
            scope.launch {
                flow.map { list ->
                    list.flatMap { s ->
                        s.photos.values.mapNotNull { p -> p.saved?.let { Triple(s.id, "p:${p.id}", it.savedAtMs) } } +
                            s.collages.mapNotNull { c -> c.saved?.let { Triple(s.id, "c:${c.id}", it.savedAtMs) } }
                    }.toSet()
                }.distinctUntilChanged().collect { kick() }
            }
        }
    }

    /** Chạy một vòng sau ~1 s; các lần gọi dồn lại thành một. */
    fun kick() {
        if (!kickPending.compareAndSet(false, true)) return
        scope.launch {
            try {
                delay(debounceMs)
            } finally {
                kickPending.set(false)
            }
            runOnce()
        }
    }

    /** Chỉ đọc bộ nhớ (gọi được từ Compose). */
    fun itemStatus(sessionId: String, key: String): ItemUpload {
        val savedAt = savedAtOf(sessionId, key) ?: return ItemUpload.NotQueued
        val state = cache[sessionId]
        val item = state?.items?.get(key)
        if (item != null && item.driveId != null && item.uploadedSavedAtMs >= savedAt) return ItemUpload.Done
        if (item?.failure != null && item.failedSavedAtMs >= savedAt) return ItemUpload.Failed(item.failure!!)
        if (!signedIn.value || needsReauth.value) return ItemUpload.NotQueued
        if (key in UploadPlanner.forcedKeys(state)) return ItemUpload.Pending
        if (!settings().uploadOnSave || savedAt < windowStart()) return ItemUpload.NotQueued
        // Đã tải rồi nhưng bản trên Drive bị dọn khi hết hạn: không tự tải lại.
        if (item != null && item.driveId == null && item.uploadedSavedAtMs >= savedAt) return ItemUpload.NotQueued
        return ItemUpload.Pending
    }

    /**
     * "Thử lại" của một mục lỗi: xóa lỗi và bộ đếm rồi chạy lại. Chạy trên IO; false khi không ghi được đĩa
     * (đã log tên lớp lỗi), để giao diện báo cho người dùng thay vì sập app.
     */
    suspend fun retry(sessionId: String, key: String): Boolean = withContext(Dispatchers.IO) {
        try {
            synchronized(lock) {
                droppedCopies.keys.removeAll { it.startsWith("$sessionId|") && it.endsWith("|$key") }
                val cur = cache[sessionId] ?: store.load(sessionId)
                val item = cur?.items?.get(key)
                if (cur != null && item != null) {
                    saveLocked(
                        cur.copy(
                            items = cur.items + (
                                key to item.copy(failure = null, failedSavedAtMs = 0, attempts = 0, nextAttemptAtMs = 0)
                                ),
                        ),
                    )
                } else {
                    publish()
                }
            }
            kick()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("Drive: thử lại lỗi: ${describe(e)}")
            false
        }
    }

    /** True khi còn việc chưa xong (kể cả đang chờ lùi thời gian), không tính lỗi vĩnh viễn. */
    fun hasPending(): Boolean = pendingCount() > 0

    suspend fun runOnce(): SyncOutcome = runMutex.withLock {
        try {
            runLocked()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("Drive: vòng đồng bộ lỗi: ${describe(e)}")
            SyncOutcome.Idle
        } finally {
            synchronized(lock) {
                uploading = null
                publish()
            }
        }
    }

    private suspend fun runLocked(): SyncOutcome {
        awaitReady()
        synchronized(lock) {
            pausedReason = null
            uploading = null
        }
        // Không xét "Tự tải lên khi Lưu" ở đây: ảnh của share luôn được tải; công tắc chỉ quyết định ảnh còn lại.
        if (!online.value || !signedIn.value) {
            synchronized(lock) { publish() }
            return SyncOutcome.Idle
        }
        var done = 0
        var outcome: SyncOutcome? = null
        for (session in sessions()) {
            val r = runSession(session.id)
            done += r.first
            r.second?.let {
                outcome = it
                synchronized(lock) { pausedReason = it.reasonVi }
            }
            if (outcome != null) break
        }
        synchronized(lock) { publish() }
        if (outcome == null && pendingCount() > 0) scheduleBackground()
        return outcome ?: if (done > 0) SyncOutcome.Done(done) else SyncOutcome.Idle
    }

    /** Trả (số việc xong, lý do dừng cả vòng hoặc null). */
    private suspend fun runSession(sessionId: String): Pair<Int, SyncOutcome.Paused?> {
        var done = 0
        var folderResets = 0
        var guard = 0
        while (guard++ < MAX_JOBS_PER_SESSION) {
            if (!online.value || !signedIn.value) return done to null
            val session = sessions().firstOrNull { it.id == sessionId } ?: return done to null
            val jobs = planFor(session, stateOf(sessionId), now()).filterNot(::isDropped)
            if (jobs.none { it !is DriveJob.EnsureFolder }) return done to null
            val job = jobs.first()
            try {
                when (job) {
                    is DriveJob.EnsureFolder -> ensureFolder(session)
                    is DriveJob.Upload -> {
                        if (!upload(job)) {
                            if (++folderResets > MAX_FOLDER_RESETS) return done to null
                            continue
                        }
                    }
                    is DriveJob.CopyToShare -> copy(session, job)
                }
                done++
            } catch (e: CancellationException) {
                throw e
            } catch (e: DriveError.QuotaFull) {
                log("Drive: hết dung lượng")
                return done to SyncOutcome.Paused(QUOTA_REASON)
            } catch (e: DriveError.NeedsSignIn) {
                log("Drive: cần đăng nhập lại")
                reportNeedsSignIn()
                return done to SyncOutcome.Paused(SIGN_IN_REASON)
            } catch (e: StopSession) {
                return done to null
            } catch (e: Exception) {
                log("Drive: lỗi không lường trước: ${describe(e)}")
                return done to null
            }
            synchronized(lock) { publish() }
        }
        return done to null
    }

    /** Ghi bền "cần đăng nhập lại" qua DriveAuth để Cài đặt và màn Buổi cùng thấy; không bao giờ ném lỗi. */
    private suspend fun reportNeedsSignIn() {
        try {
            markNeedsReauth()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("Drive: không ghi được trạng thái đăng nhập: ${describe(e)}")
        }
    }

    private suspend fun ensureFolder(session: Session) {
        var rootRetried = false
        while (true) {
            try {
                val root = ensureRoot()
                val folderId = api.createFolder(sessionFolderName(session), root)
                // Thư mục buổi được tạo lại sau khi dọn: tính hạn từ lúc này, nếu không lần dọn kế sẽ xóa ngay.
                update(session.id) {
                    it.copy(folderId = folderId, deleted = false, createdAtMs = if (it.deleted) now() else it.createdAtMs)
                }
                return
            } catch (e: DriveError.NotFound) {
                if (rootRetried) throw failedFolder(e)
                rootRetried = true
                synchronized(lock) { store.saveRoot(DriveRoot(null)) }
            } catch (e: DriveError) {
                throw failedFolder(e)
            }
        }
    }

    private fun failedFolder(e: DriveError): Exception {
        if (e is DriveError.QuotaFull || e is DriveError.NeedsSignIn) return e
        log("Drive: tạo thư mục buổi lỗi: ${describe(e)}")
        if (e.retryable) scheduleDelayedKick(RetryPolicy.nextDelayMs(1))
        return StopSession()
    }

    private suspend fun ensureRoot(): String {
        val existing = store.loadRoot()?.rootFolderId
        if (existing != null && api.exists(existing)) return existing
        val id = api.createFolder(ROOT_NAME, null)
        synchronized(lock) { store.saveRoot(DriveRoot(id)) }
        return id
    }

    /** False = thư mục buổi biến mất, đã đặt lại để tạo lại. */
    private suspend fun upload(job: DriveJob.Upload): Boolean {
        val state = stateOf(job.sessionId)
        val folderId = state?.folderId ?: return false
        val body = withContext(Dispatchers.IO) { bodyFor(job.uri) }
        if (body == null) {
            markFailed(job, "Ảnh đã bị xóa khỏi thư viện")
            return true
        }
        synchronized(lock) {
            uploading = job.fileName
            publish()
        }
        try {
            val driveId = if (job.replaceId != null) {
                api.replaceContent(job.replaceId!!, body)
                job.replaceId!!
            } else {
                api.uploadNew(job.fileName, folderId, body)
            }
            update(job.sessionId) {
                it.copy(items = it.items + (job.key to DriveItem(job.key, driveId = driveId, uploadedSavedAtMs = job.savedAtMs)))
            }
            return true
        } catch (e: DriveError.NotFound) {
            if (job.replaceId != null) {
                update(job.sessionId) {
                    val item = it.items[job.key] ?: DriveItem(job.key)
                    it.copy(items = it.items + (job.key to item.copy(driveId = null, uploadedSavedAtMs = 0)))
                }
                return true
            }
            log("Drive: thư mục buổi không còn, tạo lại")
            update(job.sessionId) {
                it.copy(
                    folderId = null,
                    items = it.items.mapValues { (_, i) -> i.copy(driveId = null, uploadedSavedAtMs = 0) },
                )
            }
            return false
        } catch (e: DriveError.QuotaFull) {
            throw e
        } catch (e: DriveError.NeedsSignIn) {
            throw e
        } catch (e: DriveError) {
            if (e.retryable) markRetry(job, e) else markFailed(job, e.messageVi)
            log("Drive: tải ${job.key} lỗi: ${describe(e)}")
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            markRetry(job, e)
            log("Drive: tải ${job.key} lỗi: ${describe(e)}")
            return true
        }
    }

    private fun markRetry(job: DriveJob.Upload, e: Exception) {
        update(job.sessionId) {
            val item = it.items[job.key] ?: DriveItem(job.key)
            val attempts = item.attempts + 1
            it.copy(
                items = it.items + (
                    job.key to item.copy(attempts = attempts, nextAttemptAtMs = now() + RetryPolicy.nextDelayMs(attempts))
                    ),
            )
        }
    }

    private fun markFailed(job: DriveJob.Upload, reason: String) {
        update(job.sessionId) {
            val item = it.items[job.key] ?: DriveItem(job.key)
            it.copy(
                items = it.items + (
                    job.key to item.copy(failure = reason, failedSavedAtMs = job.savedAtMs, attempts = 0, nextAttemptAtMs = 0)
                    ),
            )
        }
    }

    private suspend fun copy(session: Session, job: DriveJob.CopyToShare) {
        val share = stateOf(session.id)?.shares?.firstOrNull { it.id == job.shareId } ?: return
        try {
            api.copyInto(job.driveId, share.folderId, fileNameFor(session, job.key))
            update(session.id) { st ->
                st.copy(shares = st.shares.map { if (it.id == job.shareId) it.copy(copied = it.copied + job.key) else it })
            }
        } catch (e: DriveError.QuotaFull) {
            throw e
        } catch (e: DriveError.NeedsSignIn) {
            throw e
        } catch (e: DriveError) {
            log("Drive: sao chép ${job.key} lỗi: ${describe(e)}")
            if (e.retryable) {
                scheduleDelayedKick(RetryPolicy.nextDelayMs(1))
                throw StopSession()
            }
            droppedCopies[dropKey(job)] = e.messageVi
        }
    }

    /**
     * Tạo thư mục chia sẻ cho [keys]. Chạy trên IO. Ảnh của share được tải lên dù "Tự tải lên khi Lưu" đang tắt
     * (người dùng đã chủ động bấm). Khi 401 vẫn còn, ghi bền "cần đăng nhập lại".
     */
    suspend fun createShare(sessionId: String, keys: List<String>): DriveShare = withContext(Dispatchers.IO) {
        try {
            val root = ensureRoot()
            val folderId = api.createFolder(shareFolderName(now()), root)
            api.shareAnyoneReader(folderId)
            val share = DriveShare(
                id = folderId,
                folderId = folderId,
                link = api.folderLink(folderId),
                createdAtMs = now(),
                itemKeys = keys.distinct(),
            )
            update(sessionId) { it.copy(shares = it.shares + share) }
            kick()
            share
        } catch (e: DriveError.NeedsSignIn) {
            reportNeedsSignIn()
            throw e
        }
    }

    /** Các share đã tạo của buổi (kể cả đã hết hạn chưa dọn); chỉ đọc bộ nhớ đệm, không đĩa, không mạng. */
    fun shares(sessionId: String): List<DriveShare> = cache[sessionId]?.shares.orEmpty()

    /**
     * Lý do (tiếng Việt) một share chưa thể đầy đủ, hoặc null nếu còn đang chạy bình thường / đã đủ. Chỉ đọc bộ nhớ.
     * Màn QR dùng để không chờ mãi một thư mục không bao giờ đầy.
     */
    fun shareProblem(sessionId: String, shareId: String): String? {
        val state = cache[sessionId] ?: return null
        val share = state.shares.firstOrNull { it.id == shareId } ?: return null
        val remaining = share.itemKeys.filter { it !in share.copied }
        if (remaining.isEmpty()) return null
        if (needsReauth.value) return SIGN_IN_REASON
        pausedReason?.let { return it }
        for (key in remaining) {
            droppedCopies["$sessionId|$shareId|$key"]?.let { return it }
            val savedAt = savedAtOf(sessionId, key) ?: return NOT_IN_SESSION_REASON
            val item = state.items[key]
            if (item?.failure != null && item.failedSavedAtMs >= savedAt) return item.failure
        }
        return null
    }

    /**
     * Xóa share và thư mục buổi quá hạn; trả số thư mục đã xóa. Không bao giờ xóa thư mục gốc. Chờ trạng thái đăng nhập
     * nạp xong trước khi quyết định: mặc định lúc khởi động là "chưa đăng nhập" nên không được bỏ qua âm thầm.
     */
    suspend fun cleanup(): Int = runMutex.withLock {
        awaitReady()
        if (!signedIn.value) return@withLock 0
        val days = settings().retentionDays
        var deleted = 0
        for (state in synchronized(lock) { store.all() }) {
            try {
                for (share in CleanupRules.expiredShares(state, now(), days)) {
                    api.delete(share.folderId)
                    update(state.sessionId) { st -> st.copy(shares = st.shares.filterNot { it.id == share.id }) }
                    deleted++
                }
                val cur = stateOf(state.sessionId) ?: continue
                val folderId = cur.folderId
                if (!cur.deleted && folderId != null && CleanupRules.sessionFolderExpired(cur, now(), days)) {
                    api.delete(folderId)
                    // Bản trên Drive đã mất: bỏ driveId (giữ uploadedSavedAtMs để không tự tải lại ảnh cũ).
                    update(state.sessionId) {
                        it.copy(
                            deleted = true,
                            folderId = null,
                            items = it.items.mapValues { (_, i) -> i.copy(driveId = null) },
                        )
                    }
                    deleted++
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: DriveError.NeedsSignIn) {
                log("Drive: dọn dẹp dừng, cần đăng nhập lại")
                reportNeedsSignIn()
                break
            } catch (e: Exception) {
                log("Drive: dọn dẹp lỗi: ${describe(e)}")
            }
        }
        deleted
    }

    private fun isDropped(job: DriveJob): Boolean = job is DriveJob.CopyToShare && droppedCopies.containsKey(dropKey(job))

    private fun dropKey(job: DriveJob.CopyToShare) = "${job.sessionId}|${job.shareId}|${job.key}"

    private fun scheduleDelayedKick(delayMs: Long) {
        if (!delayedKickPending.compareAndSet(false, true)) return
        scope.launch {
            try {
                delay(delayMs)
            } finally {
                delayedKickPending.set(false)
            }
            kick()
        }
    }

    private fun stateOf(sessionId: String): DriveSessionState? = synchronized(lock) {
        cache[sessionId] ?: store.load(sessionId)?.also { cache[sessionId] = it }
    }

    private fun update(sessionId: String, f: (DriveSessionState) -> DriveSessionState): DriveSessionState =
        synchronized(lock) {
            val cur = cache[sessionId] ?: store.load(sessionId) ?: DriveSessionState(sessionId, createdAtMs = now())
            saveLocked(f(cur))
        }

    private fun saveLocked(next: DriveSessionState): DriveSessionState {
        store.save(next)
        cache[next.sessionId] = next
        publish()
        return next
    }

    /** Mốc `savedAtMs` cũ nhất được tự tải lên: ảnh Lưu trước `retentionDays` ngày không vào hàng đợi. */
    private fun windowStart(): Long = now() - settings().retentionDays * DAY_MS

    private fun planFor(session: Session, state: DriveSessionState?, backoffNowMs: Long): List<DriveJob> =
        UploadPlanner.plan(session, state, backoffNowMs, settings().uploadOnSave, windowStart())

    private fun pendingCount(): Int = sessions().sumOf { s ->
        val state = cache[s.id] ?: if (cacheLoaded) null else store.load(s.id)
        planFor(s, state, Long.MAX_VALUE)
            .filterNot(::isDropped)
            .count { it !is DriveJob.EnsureFolder }
    }

    private fun publish() {
        val failed = LinkedHashMap<String, String>()
        for (st in cache.values) {
            for (item in st.items.values) item.failure?.let { failed["${st.sessionId}:${item.key}"] = it }
        }
        for ((k, reason) in droppedCopies) {
            val parts = k.split("|")
            if (parts.size == 3) failed["${parts[0]}:${parts[2]}"] = reason
        }
        revision++
        _status.value = DriveStatus(
            pending = try {
                pendingCount()
            } catch (e: Exception) {
                0
            },
            uploading = uploading,
            pausedReason = pausedReason,
            failedKeys = failed,
            revision = revision,
            loaded = cacheLoaded,
        )
    }

    private fun savedAtOf(sessionId: String, key: String): Long? {
        val s = sessions().firstOrNull { it.id == sessionId } ?: return null
        return when {
            key.startsWith("p:") -> s.photos[key.substring(2)]?.saved?.savedAtMs
            key.startsWith("c:") -> s.collages.firstOrNull { it.id == key.substring(2) }?.saved?.savedAtMs
            else -> null
        }
    }

    private fun fileNameFor(session: Session, key: String): String = when {
        key.startsWith("p:") -> {
            val name = session.photos[key.substring(2)]?.displayName ?: key.substring(2)
            val dot = name.lastIndexOf('.')
            (if (dot > 0) name.substring(0, dot) else name) + "_TL.jpg"
        }
        else -> "TetherLUT_${key.substring(2)}.jpg"
    }

    private fun sessionFolderName(session: Session): String {
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(session.createdAtMs))
        val clean = ExportNaming.cleanName(session.name)
        return if (clean.isEmpty()) date else "${date}_$clean"
    }

    private fun shareFolderName(nowMs: Long): String =
        "Khach_" + SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date(nowMs))

    /** Chỉ tên lớp (và mã HTTP): thông báo lỗi có thể chứa dữ liệu nhạy cảm. */
    private fun describe(e: Exception): String =
        e.javaClass.simpleName + ((e as? DriveError.Rejected)?.let { " ${it.code}" } ?: "")

    private class StopSession : Exception()

    companion object {
        const val ROOT_NAME = "TetherLUT"
        const val QUOTA_REASON = "Drive đã đầy – giải phóng dung lượng rồi thử lại"
        const val SIGN_IN_REASON = "Cần đăng nhập lại Google Drive"
        const val NOT_IN_SESSION_REASON = "Ảnh không còn trong buổi này"
        private const val DAY_MS = 86_400_000L
        private const val MAX_JOBS_PER_SESSION = 10_000
        private const val MAX_FOLDER_RESETS = 2
    }
}
