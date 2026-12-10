package com.tetherlut.app.ui.editor

import android.app.Application
import android.graphics.Bitmap
import android.util.LruCache
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import com.tetherlut.app.media.ImageLoader
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.TextSearch
import com.tetherlut.edit.lut.CubeLut
import com.tetherlut.edit.lut.LutEntry
import com.tetherlut.edit.lut.LutGroup
import com.tetherlut.edit.resolve
import com.tetherlut.edit.session.EditTarget
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.session.SessionOps
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface LutStatus {
    data object None : LutStatus
    data class Ok(val entry: LutEntry) : LutStatus
    /** LUT đã bị xóa khỏi thư viện: hiện "LUT đã bị xóa", ảnh hiển thị/xuất như không có LUT. */
    data object Missing : LutStatus
}

/** Logic thuần của màn sửa ảnh (test được không cần Android). */
object EditorLogic {
    private const val SAVE_FAILED = "Lưu thất bại – xem log"
    private val VIETNAMESE = Regex("[àáạảãâầấậẩẫăằắặẳẵèéẹẻẽêềếệểễìíịỉĩòóọỏõôồốộổỗơờớợởỡùúụủũưừứựửữỳýỵỷỹđ]")

    /** Lớp chỉnh của bậc đang sửa. */
    fun layerOf(s: Session, target: EditTarget, photoId: String): EditLayer = when (target) {
        EditTarget.SESSION -> s.recipeLayer
        EditTarget.SCENE -> SessionOps.sceneOf(s, photoId).layer
        EditTarget.PHOTO -> s.photos.getValue(photoId).layer
    }

    /**
     * Thông số hiệu lực tới bậc đang sửa (bậc dưới không tính: sửa cảnh thì không thấy chỉnh riêng của ảnh).
     * [override] thay cho lớp của bậc đang sửa (lớp tạm trong lúc kéo thanh).
     */
    fun params(s: Session, target: EditTarget, photoId: String, override: EditLayer? = null): EditParams {
        val own = override ?: layerOf(s, target, photoId)
        return when (target) {
            EditTarget.SESSION -> resolve(own)
            EditTarget.SCENE -> resolve(s.recipeLayer, own)
            EditTarget.PHOTO -> resolve(s.recipeLayer, SessionOps.sceneOf(s, photoId).layer, own)
        }
    }

    /** LUT hiệu lực nếu bậc đang sửa chọn "Theo bậc trên" (không tự đặt LUT). */
    fun inheritedLutId(s: Session, target: EditTarget, photoId: String): String? =
        params(s, target, photoId, layerOf(s, target, photoId).withLut(null)).lutId

    fun sliderValue(s: Session, target: EditTarget, photoId: String, a: Adjust): Float = params(s, target, photoId)[a]

    fun isOverridden(s: Session, target: EditTarget, photoId: String, a: Adjust): Boolean =
        a in layerOf(s, target, photoId).values

    /** Áp một lần ghi của thanh kéo; Reset chỉ sửa (và đẩy lịch sử) khi bậc này đang đặt mục đó. */
    fun applyAction(s: Session, target: EditTarget, photoId: String, action: SliderEdits.Action): Session = when (action) {
        is SliderEdits.Action.Commit -> SessionOps.edit(s, target, photoId) { it.with(action.adjust, action.value) }
        is SliderEdits.Action.Reset ->
            if (isOverridden(s, target, photoId, action.adjust)) SessionOps.edit(s, target, photoId) { it.without(action.adjust) } else s
        is SliderEdits.Action.CommitLater -> s
    }

    fun lutStatus(params: EditParams, lib: (String) -> LutEntry?): LutStatus {
        val id = params.lutId ?: return LutStatus.None
        return lib(id)?.let { LutStatus.Ok(it) } ?: LutStatus.Missing
    }

    /** Thứ tự ảnh để vuốt: cả Buổi theo thứ tự cảnh; khi sửa cảnh chỉ các ảnh của cảnh đó. */
    fun order(s: Session, target: EditTarget, photoId: String): List<String> =
        if (target == EditTarget.SCENE) SessionOps.sceneOf(s, photoId).photoIds else s.scenes.flatMap { it.photoIds }

    fun neighbor(s: Session, target: EditTarget, photoId: String, delta: Int): String? {
        val ids = order(s, target, photoId)
        val i = ids.indexOf(photoId)
        return if (i < 0) null else ids.getOrNull(i + delta)
    }

    fun title(s: Session, target: EditTarget, photoId: String): String = when (target) {
        EditTarget.SESSION -> "Sửa công thức buổi"
        EditTarget.SCENE -> "Sửa cảnh: ${SessionOps.sceneOf(s, photoId).name}"
        EditTarget.PHOTO -> {
            val ids = order(s, target, photoId)
            "Ảnh ${ids.indexOf(photoId) + 1}/${ids.size} · ${SessionOps.sceneOf(s, photoId).name}"
        }
    }

    /** Thông báo lỗi Lưu: lời của [IllegalStateException] nếu là tiếng Việt, còn lại câu chung. */
    fun saveErrorMessage(e: Throwable): String {
        val msg = e.message
        return if (e is IllegalStateException && msg != null && VIETNAMESE.containsMatchIn(msg.lowercase())) msg else SAVE_FAILED
    }

    /** Dải LUT: yêu thích trước rồi theo tên; lọc theo nhóm (null = tất cả) và chữ tìm (không dấu). */
    fun stripEntries(entries: List<LutEntry>, groupId: String?, query: String): List<LutEntry> =
        entries.filter { (groupId == null || it.groupId == groupId) && TextSearch.matches(query.trim(), it.name) }
            .sortedWith(compareByDescending<LutEntry> { it.favorite }.thenBy { TextSearch.normalize(it.name) })
}

/** Ảnh xem trước (~2400 px) và bản nhỏ (~160 px) để dựng ảnh thu nhỏ của dải LUT. */
class PreviewImage(val photoId: String, val full: Bitmap, val small: Bitmap)

/** Thông số đưa vào PreviewRenderer kèm LUT đã nạp (null = không LUT hoặc LUT đã bị xóa). */
data class PreviewState(val params: EditParams, val lut: CubeLut?)

data class LutSnapshot(val groups: List<LutGroup>, val entries: List<LutEntry>)

class EditorViewModel(application: Application, private val savedState: SavedStateHandle) : AndroidViewModel(application) {
    private val app = application as TetherApp
    private val repo = app.repository
    val sessionId: String = checkNotNull(savedState["sessionId"])
    val target: EditTarget = savedState.get<String>("target")
        ?.let { name -> EditTarget.entries.firstOrNull { it.name == name } } ?: EditTarget.PHOTO

    private val safe = CoroutineExceptionHandler { _, e -> app.log("Màn sửa ảnh: lỗi $e") }

    val session: StateFlow<Session?> = repo.observe(sessionId)

    private val _photoId = MutableStateFlow<String>(checkNotNull(savedState["photoId"]))
    val photoId: StateFlow<String> = _photoId.asStateFlow()

    /** Lớp tạm của bậc đang sửa trong lúc kéo thanh (chỉ cho xem trước, chưa ghi file). */
    private val transient = MutableStateFlow<EditLayer?>(null)
    private val edits = SliderEdits()

    private val _luts = MutableStateFlow<LutSnapshot?>(null)
    /** null khi thư viện LUT chưa nạp xong. */
    val luts: StateFlow<LutSnapshot?> = _luts.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _previewError = MutableStateFlow<String?>(null)
    val previewError: StateFlow<String?> = _previewError.asStateFlow()

    /** Ảnh đang Lưu (Lưu chạy ở scope của app nên tiếp tục khi rời màn hình). */
    val saving: StateFlow<Set<String>> = savingIds.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val preview: StateFlow<PreviewImage?> = combine(_photoId, session) { pid, s -> s?.photos?.get(pid)?.file?.let { pid to it } }
        .distinctUntilChanged()
        .mapLatest { key -> key?.let { (pid, file) -> loadPreview(pid, File(app.store.sessionDir(sessionId), file)) } }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Thông số hiệu lực đang hiển thị (gồm lớp tạm khi kéo). */
    val params: StateFlow<EditParams?> = combine(session, _photoId, transient) { s, pid, t ->
        if (s == null || pid !in s.photos) null else runCatching { EditorLogic.params(s, target, pid, t) }.getOrNull()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val loadedLut = params.map { it?.lutId }
        .distinctUntilChanged()
        .mapLatest { id -> id to id?.let { loadLut(it) } }
        .flowOn(Dispatchers.IO)

    /** Chỉ phát khi LUT của thông số đã nạp xong (giữ khung cũ thay vì nháy ảnh không LUT). */
    val previewState: StateFlow<PreviewState?> = combine(params.filterNotNull(), loadedLut) { p, (id, lut) ->
        if (p.lutId == id) PreviewState(p, lut) else null
    }.filterNotNull().stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val thumbCache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 16).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val thumbGate = Mutex()
    @Volatile private var lastThumbError: String? = null

    init {
        viewModelScope.launch(safe) { repo.load() }
        refreshLuts()
    }

    fun refreshLuts() {
        viewModelScope.launch(safe + Dispatchers.IO) {
            _luts.value = app.withLuts { LutSnapshot(it.groups, it.entries) }
        }
    }

    fun lutEntry(id: String): LutEntry? = _luts.value?.entries?.firstOrNull { it.id == id }

    /** Ngón tay chạm xuống một thanh (detector, trước Slider). */
    fun sliderPressed() = edits.pressed()

    /** Nhả một lần chạm đứng yên trên thanh (detector, trước khi Slider báo giá trị). */
    fun sliderTapped() = edits.tapReleased()

    /** Kéo thanh: chỉ cập nhật xem trước. */
    fun drag(a: Adjust, v: Float) {
        if (!edits.change(a, v)) return
        val s = session.value ?: return
        val pid = _photoId.value
        val base = transient.value ?: runCatching { EditorLogic.layerOf(s, target, pid) }.getOrNull() ?: return
        transient.value = base.with(a, v)
    }

    /** Thả tay: ghi file và đẩy lịch sử một lần (R2); lần chạm đơn được ghi trễ để chạm 2 lần hủy được. */
    fun commitDrag() {
        persist(edits.finish())
    }

    /** Chạm 2 lần: bỏ mục ở bậc này (về giá trị bậc trên); hủy lần ghi của lần chạm đầu. */
    fun reset(a: Adjust) {
        persist(edits.reset(a))
    }

    /** `null` = "Theo bậc trên": bỏ LUT của bậc này. */
    fun setLut(ref: LutRef?) = edit("chọn LUT ${ref ?: "theo bậc trên"}") { it.withLut(ref) }

    fun undo() = change("hoàn tác") { SessionOps.undo(it, _photoId.value) }

    fun redo() = change("làm lại") { SessionOps.redo(it, _photoId.value) }

    fun applyToScene() {
        val pid = _photoId.value
        persist(edits.flush())
        app.log("UI: áp cho cả cảnh từ ảnh $pid")
        viewModelScope.launch(safe) {
            repo.update(sessionId) { SessionOps.applyPhotoToScene(it, pid) }
            val photo = repo.observe(sessionId).value?.photos?.get(pid)
            if (photo != null && !SessionOps.isEdited(photo)) _messages.tryEmit(app.getString(R.string.applied_to_scene))
        }
    }

    fun go(delta: Int) {
        val s = session.value ?: return
        val next = runCatching { EditorLogic.neighbor(s, target, _photoId.value, delta) }.getOrNull() ?: return
        persist(edits.flush()) // ghi cho ảnh hiện tại trước khi chuyển
        edits.pressed()
        transient.value = null
        _photoId.value = next
        savedState["photoId"] = next
    }

    fun save() {
        val pid = _photoId.value
        if (pid in savingIds.value) return
        savingIds.update { it + pid }
        val write = persist(edits.flush())
        app.log("UI: lưu ảnh $pid")
        app.scope.launch {
            try {
                write?.join()
                val s = repo.observe(sessionId).value ?: throw IllegalStateException("Không còn buổi này")
                val photo = s.photos[pid] ?: throw IllegalStateException("Không còn ảnh này")
                val result = app.exporter().save(s, photo, SessionOps.resolvedParams(s, pid))
                repo.update(sessionId) { cur ->
                    val p = cur.photos[pid] ?: return@update cur
                    cur.copy(photos = cur.photos + (pid to p.copy(saved = result.saved)))
                }
                val mp = result.downscaledToMp
                app.showMessage(if (mp != null) app.getString(R.string.saved_downscaled, mp) else app.getString(R.string.saved))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                app.log("Lưu ảnh $pid thất bại: $e")
                app.showMessage(EditorLogic.saveErrorMessage(e))
            } finally {
                savingIds.update { it - pid }
            }
        }
    }

    /** Ảnh thu nhỏ của ảnh đang sửa qua LUT [entry] (null = "Gốc"); cache trong bộ nhớ. */
    suspend fun lutThumb(image: PreviewImage, entry: LutEntry?): Bitmap? {
        if (entry == null) return image.small
        val key = "${image.photoId}|${entry.id}|${entry.contentHash}"
        thumbCache.get(key)?.let { return it }
        return withContext(Dispatchers.Default) {
            thumbGate.withLock {
                thumbCache.get(key)?.let { return@withLock it }
                try {
                    val lut = loadLut(entry.id) ?: return@withLock null
                    app.renderer().render(image.small, EditParams(entry.id, emptyMap()), lut).also { thumbCache.put(key, it) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    val line = "Dựng ảnh thu nhỏ LUT ${entry.name} lỗi: $e"
                    if (line != lastThumbError) app.log(line)
                    lastThumbError = line
                    null
                }
            }
        }
    }

    private fun edit(what: String, f: (EditLayer) -> EditLayer) {
        val pid = _photoId.value
        change("sửa ${target.name} $what ảnh $pid") { SessionOps.edit(it, target, pid, f) }
    }

    private fun change(what: String, f: (Session) -> Session) {
        persist(edits.flush()) // lần chạm đang chờ ghi trước, giữ đúng thứ tự lịch sử
        app.log("UI: $what")
        viewModelScope.launch(safe) { repo.update(sessionId, f) }
    }

    /**
     * Ghi các lần ghi của thanh kéo theo thứ tự trong một coroutine rồi bỏ lớp tạm (nếu chưa bị thay);
     * [SliderEdits.Action.CommitLater] được hẹn giờ quá thời gian chạm 2 lần.
     */
    private fun persist(actions: List<SliderEdits.Action>, scope: CoroutineScope = viewModelScope): Job? {
        actions.filterIsInstance<SliderEdits.Action.CommitLater>().forEach { later ->
            viewModelScope.launch(safe) {
                delay(TAP_COMMIT_DELAY_MS)
                persist(edits.fire(later.token))
            }
        }
        val writes = actions.filter { it !is SliderEdits.Action.CommitLater }
        if (writes.isEmpty()) return null
        val pid = _photoId.value
        val layer = transient.value
        writes.forEach { app.log("UI: sửa ${target.name} $it ảnh $pid") }
        return scope.launch(safe) {
            try {
                for (a in writes) repo.update(sessionId) { EditorLogic.applyAction(it, target, pid, a) }
            } finally {
                transient.compareAndSet(layer, null)
            }
        }
    }

    override fun onCleared() {
        // Rời màn hình trong lúc một lần chạm đang chờ ghi: vẫn ghi (viewModelScope đã bị hủy).
        persist(edits.flush(), app.scope)
    }

    private suspend fun loadLut(id: String): CubeLut? = try {
        app.withLuts { it.get(id) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        app.log("Không nạp được LUT $id: $e")
        null
    }

    private fun loadPreview(photoId: String, file: File): PreviewImage? = try {
        _previewError.value = null
        val full = fitLongEdge(ImageLoader.decodeSampled(file, PREVIEW_EDGE), PREVIEW_EDGE)
        val small = Bitmap.createScaledBitmap(full, scaledW(full, THUMB_EDGE), scaledH(full, THUMB_EDGE), true)
        if (small.hasAlpha()) small.setHasAlpha(false)
        PreviewImage(photoId, full, small)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        app.log("Không mở được ảnh xem trước ${file.name}: $e")
        _previewError.value = app.getString(R.string.preview_load_failed)
        null
    }

    /** decodeSampled trả cạnh dài 2400–4800 px: thu về ~2400 để vừa texture GPU và mượt khi kéo. */
    private fun fitLongEdge(bmp: Bitmap, edge: Int): Bitmap {
        if (maxOf(bmp.width, bmp.height) <= edge) return bmp
        val out = Bitmap.createScaledBitmap(bmp, scaledW(bmp, edge), scaledH(bmp, edge), true)
        if (out !== bmp) bmp.recycle()
        if (out.hasAlpha()) out.setHasAlpha(false)
        return out
    }

    private fun scaledW(b: Bitmap, edge: Int) = (b.width * edge.toFloat() / maxOf(b.width, b.height)).toInt().coerceAtLeast(1)
    private fun scaledH(b: Bitmap, edge: Int) = (b.height * edge.toFloat() / maxOf(b.width, b.height)).toInt().coerceAtLeast(1)

    private companion object {
        const val PREVIEW_EDGE = 2400
        const val THUMB_EDGE = 160

        /**
         * Lần chạm thứ hai phải chạm xuống trong doubleTapTimeout và nhả trong longPressTimeout (điều kiện của
         * detector), nên reset luôn tới trước khi hết thời gian này.
         */
        val TAP_COMMIT_DELAY_MS =
            (android.view.ViewConfiguration.getDoubleTapTimeout() + android.view.ViewConfiguration.getLongPressTimeout()).toLong()

        /** Dùng chung giữa các lần mở màn (Lưu vẫn chạy sau khi đóng màn). */
        val savingIds = MutableStateFlow<Set<String>>(emptySet())
    }
}
