package com.tetherlut.app.tablet

import com.tetherlut.app.ui.share.ClientPickLogic
import com.tetherlut.app.drive.DriveStatus
import com.tetherlut.edit.drive.DriveError
import com.tetherlut.edit.drive.DriveShare
import com.tetherlut.edit.quality.QualityFlag
import com.tetherlut.edit.session.SavedInfo
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.tablet.ShareState
import com.tetherlut.edit.tablet.TabletHub
import com.tetherlut.edit.tablet.TabletItem
import com.tetherlut.edit.tablet.TabletShareResult
import com.tetherlut.edit.tablet.TabletVisibility
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch

/**
 * Nối Buổi đang mở, cờ ảnh hỏng và Drive vào [TabletHub]. Không đụng đĩa trên Main: mọi tính toán chạy trên
 * `Dispatchers.Default`; việc dựng xem trước giao cho [warm] (luồng nền riêng của `TabletPreviews`).
 * Log chỉ có tên lớp lỗi.
 */
class TabletBridge(
    private val scope: CoroutineScope,
    private val activeId: StateFlow<String?>,
    private val sessionOf: (String) -> StateFlow<Session?>,
    private val flagsOf: (String) -> StateFlow<Map<String, Set<QualityFlag>>>,
    private val settings: StateFlow<TabletSettings>,
    private val driveStatus: StateFlow<DriveStatus>,
    private val shares: (String) -> List<DriveShare>,
    private val online: StateFlow<Boolean>,
    private val signedIn: StateFlow<Boolean>,
    private val createDriveShare: suspend (String, List<String>) -> DriveShare,
    private val retentionDays: () -> Int,
    private val warm: (String, List<Pair<String, SavedInfo>>) -> Unit,
    private val retainOnly: (String?) -> Unit,
    private val notify: (String) -> Unit,
    private val log: (String) -> Unit,
) {
    private class Gallery(val sessionId: String?, val items: List<TabletItem>, val saved: Map<String, SavedInfo>)

    private class SavedIndex(val sessionId: String, val saved: Map<String, SavedInfo>)

    @Volatile private var index: SavedIndex? = null

    // Chỉ dùng trong coroutine thư viện ảnh (tuần tự).
    private var warmedSession: String? = null
    private var warmedVersions: Map<String, Long> = emptyMap()

    fun start(hub: TabletHub): Job = scope.launch {
        launch { gallery(hub) }
        launch { retain() }
        launch { progress(hub) }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun gallery(hub: TabletHub) {
        activeId.flatMapLatest { id -> galleryOf(id) }
            .flowOn(Dispatchers.Default)
            .catch { e -> if (e is CancellationException) throw e else log("Màn khách: lỗi nối ảnh: ${e.javaClass.simpleName}") }
            .collect { g ->
                try {
                    publish(hub, g)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("Màn khách: lỗi cập nhật ảnh: ${e.javaClass.simpleName}")
                }
            }
    }

    private fun galleryOf(id: String?): Flow<Gallery> {
        if (id == null) return flowOf(EMPTY)
        return combine(sessionOf(id), flagsOf(id), settings) { session, flags, st ->
            if (session == null) EMPTY else build(id, session, flags, st.hideFlagged)
        }
    }

    private fun build(id: String, session: Session, flags: Map<String, Set<QualityFlag>>, hideFlagged: Boolean): Gallery {
        val items = TabletVisibility.items(session, ClientPickLogic.pickable(session), flags, hideFlagged)
        val saved = HashMap<String, SavedInfo>(items.size * 2)
        for (item in items) {
            val info = savedOf(session, item.key) ?: continue
            saved[item.key] = info
        }
        return Gallery(id, items, saved)
    }

    private fun savedOf(session: Session, key: String): SavedInfo? = when {
        key.startsWith("p:") -> session.photos[key.substring(2)]?.saved
        key.startsWith("c:") -> session.collages.firstOrNull { it.id == key.substring(2) }?.saved
        else -> null
    }

    private fun publish(hub: TabletHub, g: Gallery) {
        val sid = g.sessionId
        if (sid != warmedSession) {
            warmedSession = sid
            warmedVersions = emptyMap()
        }
        index = if (sid == null) null else SavedIndex(sid, g.saved)
        val fresh = if (sid == null) {
            emptyList()
        } else {
            g.items.filter { warmedVersions[it.key] != it.v }.mapNotNull { item -> g.saved[item.key]?.let { item.key to it } }
        }
        warmedVersions = g.items.associate { it.key to it.v }
        hub.setGallery(sid, g.items)
        if (sid != null && fresh.isNotEmpty()) {
            try {
                warm(sid, fresh)
            } catch (e: Exception) {
                log("Màn khách: lỗi dựng xem trước: ${e.javaClass.simpleName}")
            }
        }
    }

    private suspend fun retain() {
        activeId.collect { id ->
            try {
                retainOnly(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("Màn khách: lỗi dọn cache xem trước: ${e.javaClass.simpleName}")
            }
        }
    }

    private suspend fun progress(hub: TabletHub) {
        combine(driveStatus, hub.snapshot) { _, snap -> snap }
            .flowOn(Dispatchers.Default)
            .catch { e -> if (e is CancellationException) throw e else log("Màn khách: lỗi tiến độ: ${e.javaClass.simpleName}") }
            .collect { snap ->
                val sid = snap.sessionId
                val view = snap.share
                if (sid != null && view != null && view.shareId != null && view.state == ShareState.READY) {
                    try {
                        val share = shares(sid).firstOrNull { it.id == view.shareId }
                        if (share != null) {
                            val (copied, total) = ClientPickLogic.progress(share)
                            hub.updateShareProgress(share.id, copied, total)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        log("Màn khách: lỗi đọc tiến độ Drive: ${e.javaClass.simpleName}")
                    }
                }
            }
    }

    suspend fun createShare(sessionId: String, keys: List<String>): TabletShareResult {
        ClientPickLogic.createDisabledReason(online.value, signedIn.value, keys.size)?.let {
            return TabletShareResult.Failed(it)
        }
        return try {
            val share = createDriveShare(sessionId, keys)
            val total = ClientPickLogic.progress(share).second.takeIf { it > 0 } ?: keys.size
            try {
                notify("Khách lấy $total ảnh – QR đang hiện trên máy tính bảng")
            } catch (e: Exception) {
                log("Màn khách: lỗi báo thợ: ${e.javaClass.simpleName}")
            }
            TabletShareResult.Ready(share.id, total, retentionDays())
        } catch (e: CancellationException) {
            throw e
        } catch (e: DriveError.NeedsSignIn) {
            log("Màn khách: tạo QR cần đăng nhập lại Drive")
            TabletShareResult.Failed("Cần đăng nhập lại Google Drive trên điện thoại")
        } catch (e: Throwable) {
            log("Màn khách: tạo QR lỗi: ${e.javaClass.simpleName}")
            TabletShareResult.Failed(TabletHub.FAIL_MESSAGE)
        }
    }

    /** Link thư mục chia sẻ của Buổi đang mở; null nếu không có. Chỉ đọc bộ nhớ đệm. */
    fun shareLink(shareId: String): String? {
        val sid = activeId.value ?: return null
        return try {
            shares(sid).firstOrNull { it.id == shareId }?.let { ClientPickLogic.shareLink(it) }
        } catch (e: Exception) {
            log("Màn khách: lỗi đọc link chia sẻ: ${e.javaClass.simpleName}")
            null
        }
    }

    /** Bản đã Lưu của mục đang hiện trên màn khách (đã qua bộ lọc ẩn ảnh hỏng); null nếu không còn. */
    fun saved(sessionId: String, key: String): SavedInfo? {
        val idx = index ?: return null
        return if (idx.sessionId == sessionId) idx.saved[key] else null
    }

    private companion object {
        val EMPTY = Gallery(null, emptyList(), emptyMap())
    }
}
