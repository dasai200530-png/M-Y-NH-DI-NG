package com.tetherlut.app.ui.editor

import android.net.Uri
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import com.tetherlut.app.beauty.BeautyNeeds
import com.tetherlut.app.render.RenderKeys
import com.tetherlut.edit.logo.LogoLayout
import com.tetherlut.edit.session.SavedInfo
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.session.SessionOps
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Lưu một ảnh ra thư viện (dùng chung cho màn sửa ảnh và nút LƯU ở màn Chụp). Chạy trên `app.scope` nên vẫn xong
 * khi đã rời màn. Trạng thái đang lưu dùng chung qua [savingIds].
 */
object PhotoSaving {
    /** Dùng chung giữa các lần mở màn (Lưu vẫn chạy sau khi đóng màn). */
    val savingIds = MutableStateFlow<Set<String>>(emptySet())
    val savingDetectIds = MutableStateFlow<Set<String>>(emptySet())
    val saving: StateFlow<Set<String>> = savingIds.asStateFlow()

    /** [before]: việc phải xong trước khi đọc buổi (vd. ghi lần sửa đang chờ). Trả false nếu ảnh đang được lưu. */
    fun save(app: TetherApp, sessionId: String, pid: String, before: suspend () -> Unit = {}): Boolean {
        if (pid in savingIds.value) return false
        savingIds.update { it + pid }
        app.log("UI: lưu ảnh $pid")
        app.scope.launch {
            try {
                before()
                val s = app.repository.observe(sessionId).value ?: throw IllegalStateException("Không còn buổi này")
                val photo = s.photos[pid] ?: throw IllegalStateException("Không còn ảnh này")
                val params = SessionOps.resolvedParams(s, pid)
                // Có làm đẹp hoặc xóa phông: cần kết quả phân tích (chưa có thì phân tích trước); lỗi → vẫn Lưu, không
                // làm đẹp / không xóa phông.
                val analysis = if (BeautyNeeds.needAnalysis(params)) {
                    savingDetectIds.update { it + pid }
                    try {
                        app.photoRenderer.analysisFor(s, photo, params)
                    } finally {
                        savingDetectIds.update { it - pid }
                    }
                } else {
                    null
                }
                val beauty = analysis?.plan
                val result = app.exporter().save(s, photo, params, beauty, analysis?.key, analysis?.person)
                app.repository.update(sessionId) { cur ->
                    val p = cur.photos[pid] ?: return@update cur
                    cur.copy(photos = cur.photos + (pid to p.copy(saved = result.saved)))
                }
                val mp = result.downscaledToMp
                val notice = EditorLogic.saveNotice(BeautyLogic.hasBeauty(params), beauty != null, result.beautyDropped, mp)
                app.showMessage(
                    when (notice) {
                        SaveNotice.NO_BEAUTY_ANALYSIS -> app.getString(R.string.saved_without_beauty)
                        SaveNotice.NO_BEAUTY_GPU -> app.getString(R.string.saved_without_beauty_gpu)
                        SaveNotice.DOWNSCALED -> app.getString(R.string.saved_downscaled, mp)
                        SaveNotice.SAVED -> app.getString(R.string.saved)
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                app.log("Lưu ảnh $pid thất bại: $e")
                app.showMessage(EditorLogic.saveErrorMessage(e))
            } finally {
                savingIds.update { it - pid }
            }
        }
        return true
    }

    /** Địa chỉ bản lưu khớp với chỉnh hiện tại của ảnh; đã cũ, chưa có hay đã bị xóa khỏi thư viện thì lưu lại. null = lưu lỗi. */
    suspend fun fresh(app: TetherApp, sessionId: String, pid: String): String? {
        savingIds.first { pid !in it }
        val s = app.repository.observe(sessionId).value ?: return null
        val old = s.photos[pid]?.saved
        if (old != null && isCurrent(app, s, pid, old)) return old.uri
        save(app, sessionId, pid)
        savingIds.first { pid !in it }
        return app.repository.observe(sessionId).value?.photos?.get(pid)?.saved?.takeIf { it != old }?.uri
    }

    private suspend fun isCurrent(app: TetherApp, s: Session, pid: String, saved: SavedInfo): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val key = RenderKeys.current(s, pid, app.withLuts { it.entries }, LogoLayout.photoKey(app.settings.get().logo)) {
                app.analysis.cachedKey(s.id, pid)
            }
            key == saved.renderKey && app.contentResolver.openFileDescriptor(Uri.parse(saved.uri), "r")?.use { true } == true
        }.getOrDefault(false)
    }
}
