package com.tetherlut.app.ui.collage

import android.app.Application
import android.graphics.Bitmap
import android.util.LruCache
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import com.tetherlut.app.render.RenderKeys
import com.tetherlut.app.template.CollageRenderer
import com.tetherlut.edit.session.Collage
import com.tetherlut.edit.session.CollageSlot
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.session.SessionOps
import com.tetherlut.edit.template.Template
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Màn ghép: giữ bản nháp của ảnh ghép (chạm/kéo cập nhật ngay, ghi vào Buổi sau 300 ms ngừng thao tác), dựng ảnh xem
 * trước sau 150 ms ngừng thao tác (ảnh trong ô là ảnh đã chỉnh cạnh dài ≤ 1600, giữ đệm), và Lưu.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class CollageViewModel(application: Application, savedState: SavedStateHandle) : AndroidViewModel(application) {
    private val app = application as TetherApp
    private val repo = app.repository
    val sessionId: String = checkNotNull(savedState["sessionId"])
    val collageId: String = checkNotNull(savedState["collageId"])

    private val safe = CoroutineExceptionHandler { _, e -> app.log("Màn ghép: lỗi $e") }

    val session: StateFlow<Session?> = repo.observe(sessionId)

    private val _draft = MutableStateFlow<Collage?>(null)

    /** Ảnh ghép đang sửa (null cho tới khi đọc xong, hoặc khi ảnh ghép không còn). */
    val collage: StateFlow<Collage?> = _draft.asStateFlow()

    private val _template = MutableStateFlow<Template?>(null)
    val template: StateFlow<Template?> = _template.asStateFlow()

    /** Ảnh ghép hoặc mẫu của nó không còn: hiện thông báo thay cho màn sửa. */
    private val _missing = MutableStateFlow(false)
    val missing: StateFlow<Boolean> = _missing.asStateFlow()

    private val _selectedSlot = MutableStateFlow(0)
    val selectedSlot: StateFlow<Int> = _selectedSlot.asStateFlow()

    private val _preview = MutableStateFlow<Bitmap?>(null)
    val preview: StateFlow<Bitmap?> = _preview.asStateFlow()

    private val _saving = MutableStateFlow(false)
    val saving: StateFlow<Boolean> = _saving.asStateFlow()

    private val outW: Int = (app.resources.displayMetrics.widthPixels).coerceIn(320, 1080)

    /** Ảnh nguồn của ô theo (mã ảnh, khóa render): chỉ đọc, không bao giờ thu hồi; bộ dựng nhận bản sao. */
    private val sources = object : LruCache<String, Bitmap>(SOURCE_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val sizes = java.util.concurrent.ConcurrentHashMap<String, Pair<Int, Int>>()
    private var persistJob: Job? = null
    private val dirty = DirtyFlag()

    init {
        viewModelScope.launch(safe) {
            val s = session.filterNotNull().first()
            val c = s.collages.firstOrNull { it.id == collageId }
            val t = withContext(Dispatchers.IO) { app.templates.all().firstOrNull { it.template.id == c?.templateId }?.template }
            if (c == null || t == null) {
                _missing.value = true
                return@launch
            }
            _template.value = t
            _draft.value = c
        }
        viewModelScope.launch(safe) {
            combine(_draft.filterNotNull(), session.filterNotNull().map { it.photos }.distinctUntilChanged()) { c, _ -> c }
                .debounce(PREVIEW_DEBOUNCE_MS)
                .collectLatest { renderPreview(it) }
        }
    }

    fun selectSlot(slot: Int) {
        _selectedSlot.value = slot
    }

    fun setPhoto(slot: Int, photoId: String) = edit { it.copy(slots = it.slots + (slot to CollageSlot(photoId))) }

    fun setText(id: String, text: String) = edit { it.copy(texts = it.texts + (id to text)) }

    /** Kéo ảnh của ô đang chọn đi `(dx, dy)` điểm ảnh màn hình; [viewW]/[viewH] là cỡ khung xem trước. */
    fun drag(dx: Float, dy: Float, viewW: Float, viewH: Float) {
        val (_, c, cell) = selected() ?: return
        val s = c.slots[cell.slot] ?: return
        val (iw, ih) = sizes[s.photoId] ?: return
        val (cx, cy) = CollageGestures.toCellFrame(dx, dy, cell.rotation)
        val next = CollageGestures.applyDrag(s, cx, cy, cell.w * viewW, cell.h * viewH, iw.toFloat(), ih.toFloat())
        if (next != s) edit { it.copy(slots = it.slots + (cell.slot to next)) }
    }

    fun zoom(factor: Float) {
        val (_, c, cell) = selected() ?: return
        val s = c.slots[cell.slot] ?: return
        val next = CollageGestures.applyZoom(s, factor)
        if (next != s) edit { it.copy(slots = it.slots + (cell.slot to next)) }
    }

    private fun selected(): Triple<Template, Collage, com.tetherlut.edit.template.TemplateCell>? {
        val t = _template.value ?: return null
        val c = _draft.value ?: return null
        val cell = t.cells.firstOrNull { it.slot == _selectedSlot.value } ?: return null
        return Triple(t, c, cell)
    }

    private fun edit(change: (Collage) -> Collage) {
        val c = _draft.value ?: return
        _draft.value = change(c)
        // Thứ tự bắt buộc: gán _draft trước rồi mới mark(), để persistNow đọc thế hệ cờ luôn thấy bản nháp mới nhất.
        dirty.mark()
        persistJob?.cancel()
        persistJob = viewModelScope.launch(safe) {
            delay(PERSIST_DEBOUNCE_MS)
            persistNow()
        }
    }

    /** Ghi chữ và ô của bản nháp vào Buổi (giữ nguyên `saved`). */
    private suspend fun persistNow() {
        if (!dirty.isDirty) return
        // Đọc thế hệ trước khi lấy bản nháp; cờ chỉ tắt sau khi ghi xong (hủy/lỗi giữa chừng thì cờ vẫn bật).
        val gen = dirty.current()
        val d = _draft.value ?: return
        // Ảnh bị xóa khỏi Buổi trong lúc mở màn hình: không ghi lại ô trỏ tới ảnh đó.
        repo.update(sessionId) { s ->
            SessionOps.updateCollage(s, collageId) {
                it.copy(slots = d.slots.filterValues { slot -> slot.photoId in s.photos }, texts = d.texts)
            }
        }
        dirty.written(gen)
    }

    override fun onCleared() {
        // viewModelScope đã bị đóng trước khi onCleared chạy nên persistJob đã hủy: dựa vào cờ, ghi ở scope của app.
        if (dirty.isDirty) app.scope.launch { persistNow() }
        super.onCleared()
    }

    /** Lưu ảnh ghép vào thư viện ảnh; chạy ở scope của app để không dừng giữa chừng khi rời màn hình. */
    fun save() {
        if (_saving.value) return
        if (_draft.value == null) return
        _saving.value = true
        app.log("UI: lưu ảnh ghép $collageId")
        app.scope.launch {
            try {
                persistNow()
                val c = _draft.value ?: return@launch
                val s = session.value ?: throw IllegalStateException(app.getString(R.string.action_failed))
                val info = app.collageExporter.save(s, c)
                repo.update(sessionId) { cur -> SessionOps.updateCollage(cur, collageId) { it.copy(saved = info) } }
                _draft.value = _draft.value?.copy(saved = info)
                app.showMessage(app.getString(R.string.collage_saved))
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalStateException) {
                // "Còn ô chưa có ảnh" và các lỗi có lời tiếng Việt: hiện nguyên câu.
                app.log("Lưu ảnh ghép lỗi: $e")
                app.showMessage(e.message ?: app.getString(R.string.action_failed))
            } catch (e: Throwable) {
                app.log("Lưu ảnh ghép lỗi: $e")
                app.showMessage(app.getString(R.string.action_failed))
            } finally {
                _saving.value = false
            }
        }
    }

    private suspend fun renderPreview(c: Collage) {
        val t = _template.value ?: return
        val s = session.value ?: return
        try {
            // Vẽ Canvas, giải mã ảnh mẫu và kiểm tra tệp đều nặng: không chạy trên main thread.
            val bmp = withContext(Dispatchers.Default) {
                CollageRenderer.render(
                    t, c, outW, s.name, System.currentTimeMillis(),
                    photo = { photoId, edge -> sourceCopy(s, photoId, edge) },
                    image = { name -> app.templates.image(t.id, name) },
                    logo = null,
                    placeholders = true,
                )
            }
            _preview.value = bmp
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            app.log("Xem trước ảnh ghép lỗi: $e")
        }
    }

    /** Bản sao (bộ dựng sẽ thu hồi) của ảnh đã chỉnh của [photoId], cạnh dài ≤ [edge]; null nếu ảnh không còn. */
    private suspend fun sourceCopy(s: Session, photoId: String, edge: Int): Bitmap? {
        val photo = s.photos[photoId] ?: return null
        if (!File(app.store.sessionDir(s.id), photo.file).exists()) return null
        val key = photoId + "|" + RenderKeys.current(s, photoId, app.luts.entries, null) { app.analysis.cachedKey(s.id, photoId) }
        val src = sources.get(key) ?: try {
            app.photoRenderer.render(s, photoId, MAX_SOURCE_EDGE).also { sources.put(key, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            app.log("Ảnh ghép: không dựng được ảnh $photoId: $e")
            return null
        }
        sizes[photoId] = src.width to src.height
        return withContext(Dispatchers.Default) {
            val long = maxOf(src.width, src.height)
            if (long <= edge) {
                src.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                val k = edge.toDouble() / long
                Bitmap.createScaledBitmap(
                    src, (src.width * k).roundToInt().coerceAtLeast(1), (src.height * k).roundToInt().coerceAtLeast(1), true,
                )
            }
        }
    }

    private companion object {
        const val PREVIEW_DEBOUNCE_MS = 150L
        const val PERSIST_DEBOUNCE_MS = 300L
        const val MAX_SOURCE_EDGE = 1600
        const val SOURCE_CACHE_BYTES = 48 * 1024 * 1024
    }
}
