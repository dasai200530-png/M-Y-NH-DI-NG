package com.tetherlut.edit.tablet

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface TabletShareResult {
    data class Ready(val shareId: String, val total: Int, val retentionDays: Int) : TabletShareResult
    data class Failed(val messageVi: String) : TabletShareResult
}

/** Trạng thái màn khách. Gọi được từ nhiều luồng; mọi thay đổi trạng thái nằm trong [lock]. */
class TabletHub(
    private val scope: CoroutineScope,
    private val createShare: suspend (sessionId: String, keys: List<String>) -> TabletShareResult,
    private val log: (String) -> Unit,
) {
    private val lock = Any()
    private val state = MutableStateFlow(TabletSnapshot())
    private var shareToken = 0L

    val snapshot: StateFlow<TabletSnapshot> get() = state

    fun setGallery(sessionId: String?, items: List<TabletItem>) {
        var dropped = false
        synchronized(lock) {
            val cur = state.value
            val next = if (sessionId != cur.sessionId) {
                dropped = cur.share?.state == ShareState.CREATING
                shareToken++
                TabletSnapshot(sessionId, items, emptyList(), null)
            } else {
                val keep = cur.selected.toSet()
                cur.copy(items = items, selected = items.map { it.key }.filter { it in keep })
            }
            state.value = next
        }
        if (dropped) log("Bỏ kết quả tạo QR của buổi cũ")
    }

    fun onClientMessage(text: String) {
        val msg = TabletProtocol.decode(text) ?: return
        try {
            when (msg) {
                is ClientMessage.Select -> select(msg)
                is ClientMessage.Take -> take(msg.sessionId)
                ClientMessage.Done -> synchronized(lock) {
                    shareToken++
                    state.value = state.value.copy(share = null, selected = emptyList())
                }
                ClientMessage.Dismiss -> synchronized(lock) {
                    val cur = state.value
                    if (cur.share?.state == ShareState.FAILED) state.value = cur.copy(share = null)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("Lỗi xử lý thông điệp màn khách: ${e.javaClass.simpleName}")
        }
    }

    fun updateShareProgress(shareId: String, copied: Int, total: Int) {
        synchronized(lock) {
            val cur = state.value
            val share = cur.share ?: return
            if (share.state != ShareState.READY || share.shareId != shareId) return
            state.value = cur.copy(share = share.copy(copied = copied, total = total))
        }
    }

    private fun select(msg: ClientMessage.Select) = synchronized(lock) {
        val cur = state.value
        if (msg.sessionId != cur.sessionId) return@synchronized
        val st = cur.share?.state
        if (st == ShareState.CREATING || st == ShareState.READY) return@synchronized
        val want = msg.keys.toSet()
        state.value = cur.copy(selected = cur.items.map { it.key }.filter { it in want })
    }

    private fun take(sid: String) {
        val keys: List<String>
        val token: Long
        synchronized(lock) {
            val cur = state.value
            if (sid != cur.sessionId || cur.selected.isEmpty()) return
            val st = cur.share?.state
            if (st == ShareState.CREATING || st == ShareState.READY) return
            keys = cur.selected
            token = ++shareToken
            state.value = cur.copy(share = TabletShareView(ShareState.CREATING))
        }
        scope.launch {
            val result = try {
                createShare(sid, keys)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                log("Tạo QR lỗi: ${e.javaClass.simpleName}")
                TabletShareResult.Failed(FAIL_MESSAGE)
            }
            apply(sid, token, result)
        }
    }

    private fun apply(sid: String, token: Long, result: TabletShareResult) {
        var stale = false
        synchronized(lock) {
            val cur = state.value
            if (cur.sessionId != sid || token != shareToken || cur.share?.state != ShareState.CREATING) {
                stale = true
            } else {
                val view = when (result) {
                    is TabletShareResult.Ready -> TabletShareView(
                        ShareState.READY,
                        shareId = result.shareId,
                        total = result.total,
                        retentionDays = result.retentionDays,
                    )
                    is TabletShareResult.Failed -> TabletShareView(ShareState.FAILED, message = result.messageVi)
                }
                state.value = cur.copy(share = view)
            }
        }
        if (stale) log("Bỏ kết quả tạo QR đã cũ")
    }

    companion object {
        const val FAIL_MESSAGE = "Không tạo được mã QR, thử lại"
    }
}
