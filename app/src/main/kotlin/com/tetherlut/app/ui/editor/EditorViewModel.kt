package com.tetherlut.app.ui.editor

import android.app.Application
import android.graphics.Bitmap
import android.util.LruCache
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import com.tetherlut.app.beauty.AnalysisStatus
import com.tetherlut.app.media.ImageLoader
import com.tetherlut.app.render.RenderKeys
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.BeautyScope
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.TextSearch
import com.tetherlut.edit.beauty.BeautyPlan
import com.tetherlut.edit.beauty.BeautyPlanner
import com.tetherlut.edit.beauty.CategoryMask
import com.tetherlut.edit.beauty.PhotoAnalysis
import com.tetherlut.edit.beauty.SkinMask
import com.tetherlut.edit.beauty.SkinMasks
import com.tetherlut.edit.lut.CubeLut
import com.tetherlut.edit.lut.LutEntry
import com.tetherlut.edit.lut.LutGroup
import com.tetherlut.edit.resolve
import com.tetherlut.edit.session.EditTarget
import com.tetherlut.edit.session.Photo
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
import kotlinx.coroutines.flow.transformLatest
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

    /**
     * Áp một lần ghi của thanh kéo (chung hoặc theo khuôn mặt); Reset chỉ sửa (và đẩy lịch sử) khi bậc này
     * (hoặc khuôn mặt này) đang đặt mục đó.
     */
    fun applyAction(s: Session, target: EditTarget, photoId: String, action: SliderEdits.Action): Session = when (action) {
        is SliderEdits.Action.Commit ->
            SessionOps.edit(s, target, photoId) { BeautyLogic.change(it, action.face, action.adjust, action.value) }
        is SliderEdits.Action.Reset ->
            if (BeautyLogic.isOverridden(s, target, photoId, action.face, action.adjust)) {
                SessionOps.edit(s, target, photoId) { BeautyLogic.change(it, action.face, action.adjust, null) }
            } else {
                s
            }
        is SliderEdits.Action.CommitLater -> s
    }

    /**
     * Ảnh có chỉnh riêng mà "Áp cho cả cảnh" chuyển được lên cảnh (giá trị hoặc LUT); chỉnh theo khuôn mặt ở lại
     * ảnh nên không tính (khác `SessionOps.isEdited`, vốn tính cả chỉnh theo mặt cho chấm "đã sửa").
     */
    fun hasSceneEdit(photo: Photo): Boolean = photo.layer.values.isNotEmpty() || photo.layer.lutId != null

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

    /**
     * Câu báo sau khi Lưu xong: cần làm đẹp ([wantedBeauty]) mà không có kế hoạch ([hadPlan] false) = không phân tích
     * được ảnh; có kế hoạch mà bộ xuất bỏ làm đẹp ([beautyDropped]) = lỗi GPU khi làm đẹp.
     */
    fun saveNotice(wantedBeauty: Boolean, hadPlan: Boolean, beautyDropped: Boolean, downscaledMp: Int?): SaveNotice = when {
        wantedBeauty && !hadPlan -> SaveNotice.NO_BEAUTY_ANALYSIS
        beautyDropped -> SaveNotice.NO_BEAUTY_GPU
        downscaledMp != null -> SaveNotice.DOWNSCALED
        else -> SaveNotice.SAVED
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

/** Loại câu báo sau khi Lưu xong (xem [EditorLogic.saveNotice]). */
enum class SaveNotice { SAVED, DOWNSCALED, NO_BEAUTY_ANALYSIS, NO_BEAUTY_GPU }

/** Logic thuần của tab Làm đẹp: thanh chung ("Tất cả", `face == null`) hoặc theo khuôn mặt (0-based). */
object BeautyLogic {
    /**
     * Báo "Mặt nghiêng – không bóp mặt" khi mặt đang chọn nghiêng, hoặc ở "Tất cả" ([selected] null) khi mọi mặt
     * đều nghiêng. [turned] = mặt k nghiêng ([FaceScan.turnedFaces]).
     */
    fun showTurnedNotice(turned: List<Boolean>, selected: Int?): Boolean =
        if (selected != null) turned.getOrElse(selected) { false } else turned.isNotEmpty() && turned.all { it }

    /** Giá trị thanh tới bậc đang sửa; khi chọn một mặt là giá trị hiệu lực của mặt đó (`forFace`). */
    fun sliderValue(s: Session, target: EditTarget, photoId: String, face: Int?, a: Adjust): Float {
        val p = EditorLogic.params(s, target, photoId)
        return if (face == null) p[a] else p.forFace(face, a)
    }

    /** Bậc đang sửa đặt mục này (chung), hoặc mặt [face] của bậc đó đè mục này. */
    fun isOverridden(s: Session, target: EditTarget, photoId: String, face: Int?, a: Adjust): Boolean {
        val layer = EditorLogic.layerOf(s, target, photoId)
        return if (face == null) a in layer.values else layer.faces[face]?.containsKey(a) == true
    }

    /** Thanh tác động lên khuôn mặt bị khóa khi ảnh không có mặt nào; Mịn da/Trắng da luôn mở (da cơ thể). */
    fun faceEnabled(a: Adjust, faceCount: Int): Boolean =
        a == Adjust.SKIN_SMOOTH || a == Adjust.SKIN_WHITEN || faceCount > 0

    /** Đặt ([v] khác null) hoặc bỏ ([v] null) mục [a]: chung khi `face == null`, ngược lại cho riêng mặt [face]. */
    fun change(layer: EditLayer, face: Int?, a: Adjust, v: Float?): EditLayer = when {
        face == null && v != null -> layer.with(a, v)
        face == null -> layer.without(a)
        v != null -> layer.withFace(face, a, v)
        else -> layer.withoutFace(face, a)
    }

    fun hasBeauty(p: EditParams): Boolean = RenderKeys.hasBeauty(p)
}

/** Trạng thái phân tích khuôn mặt của ảnh [photoId] đang mở ([result] có khi [status] = DONE). */
data class FaceScan(
    val photoId: String,
    val status: AnalysisStatus,
    val result: Pair<PhotoAnalysis, CategoryMask>? = null,
) {
    val faceCount: Int get() = result?.first?.faces?.size ?: 0

    /** Mặt k nghiêng (không bóp mặt, `FaceData.isFrontal` sai) theo thứ tự trái→phải; rỗng khi chưa có kết quả. */
    val turnedFaces: List<Boolean>
        get() = result?.first?.let { a -> a.faces.map { !it.isFrontal(a.imageW, a.imageH) } }.orEmpty()
}

/** Kế hoạch làm đẹp đã dựng cho ảnh [photoId] (null = không làm đẹp). */
class BeautyFor(val photoId: String, val plan: BeautyPlan?)

/** Ảnh xem trước (~2400 px) và bản nhỏ (~160 px) để dựng ảnh thu nhỏ của dải LUT. */
class PreviewImage(val photoId: String, val full: Bitmap, val small: Bitmap)

/**
 * Thông số đưa vào PreviewRenderer kèm LUT đã nạp (null = không LUT hoặc LUT đã bị xóa) và kế hoạch làm đẹp.
 * [beauty] giữ nguyên đối tượng khi chỉ đổi màu, nên PreviewRenderer không chạy lại lượt làm đẹp.
 */
data class PreviewState(val params: EditParams, val lut: CubeLut?, val beauty: BeautyFor? = null)

/** Đầu vào của kế hoạch làm đẹp: chỉ các giá trị làm đẹp, khuôn mặt và kết quả phân tích của ảnh. */
private data class BeautyInputs(
    val photoId: String,
    val values: Map<Adjust, Float>,
    val faces: Map<Int, Map<Adjust, Float>>,
    val result: Pair<PhotoAnalysis, CategoryMask>?,
)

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

    /** Ảnh đang Lưu mà đang chờ kết quả phân tích khuôn mặt (để làm đẹp) trước khi xuất. */
    val savingDetect: StateFlow<Set<String>> = savingDetectIds.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val preview: StateFlow<PreviewImage?> = combine(_photoId, session) { pid, s -> s?.photos?.get(pid)?.file?.let { pid to it } }
        .distinctUntilChanged()
        .mapLatest { key -> key?.let { (pid, file) -> loadPreview(pid, File(app.store.sessionDir(sessionId), file)) } }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Thông số hiệu lực đang hiển thị (gồm lớp tạm khi kéo) kèm ảnh của chúng. */
    private val paramsFor: StateFlow<Pair<String, EditParams>?> = combine(session, _photoId, transient) { s, pid, t ->
        if (s == null || pid !in s.photos) null else runCatching { pid to EditorLogic.params(s, target, pid, t) }.getOrNull()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Thông số hiệu lực đang hiển thị (gồm lớp tạm khi kéo). */
    val params: StateFlow<EditParams?> = paramsFor.map { it?.second }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * Phân tích khuôn mặt của ảnh đang mở, chạy nền khi mở ảnh (đọc cache trên đĩa trước). Lỗi → FAILED,
     * chỉ tắt làm đẹp; các tab khác vẫn chạy.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val faceScan: StateFlow<FaceScan?> = combine(_photoId, session) { pid, s -> s?.photos?.get(pid)?.file?.let { pid to it } }
        .distinctUntilChanged()
        .transformLatest { key ->
            if (key == null) {
                emit(null)
            } else {
                scan(key.first, key.second) { emit(it) }
            }
        }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _face = MutableStateFlow<Int?>(null)

    @Volatile private var masksCache: Triple<PhotoAnalysis, CategoryMask, SkinMasks>? = null

    /** Khuôn mặt đang chọn ở tab Làm đẹp (null = "Tất cả"); chỉ dùng khi sửa ảnh. */
    val face: StateFlow<Int?> = _face.asStateFlow()

    /**
     * Kế hoạch làm đẹp của ảnh, dựng ngoài main thread và chỉ dựng lại khi đầu vào làm đẹp đổi (giá trị làm đẹp,
     * khuôn mặt, kết quả phân tích): đổi màu giữ nguyên đối tượng kế hoạch.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val beautyFor = combine(paramsFor.filterNotNull(), faceScan) { (pid, p), scan ->
        BeautyInputs(pid, Adjust.beauty.filter { it.scope == BeautyScope.FACE }.associateWith { p[it] }, p.faces, scan?.takeIf { it.photoId == pid }?.result)
    }
        .distinctUntilChanged()
        .mapLatest { BeautyFor(it.photoId, planFor(it)) }
        .flowOn(Dispatchers.Default)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val loadedLut = params.map { it?.lutId }
        .distinctUntilChanged()
        .mapLatest { id -> id to id?.let { loadLut(it) } }
        .flowOn(Dispatchers.IO)

    /** Chỉ phát khi LUT của thông số đã nạp xong (giữ khung cũ thay vì nháy ảnh không LUT). */
    val previewState: StateFlow<PreviewState?> = combine(params.filterNotNull(), loadedLut, beautyFor) { p, (id, lut), b ->
        if (p.lutId == id) PreviewState(p, lut, b) else null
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
        val face = faceFor(a)
        if (!edits.change(a, v, face)) return
        val s = session.value ?: return
        val pid = _photoId.value
        val base = transient.value ?: runCatching { EditorLogic.layerOf(s, target, pid) }.getOrNull() ?: return
        transient.value = BeautyLogic.change(base, face, a, v)
    }

    /** Thả tay: ghi file và đẩy lịch sử một lần (R2); lần chạm đơn được ghi trễ để chạm 2 lần hủy được. */
    fun commitDrag() {
        persist(edits.finish())
    }

    /** Chạm 2 lần: bỏ mục ở bậc này (hoặc của khuôn mặt đang chọn); hủy lần ghi của lần chạm đầu. */
    fun reset(a: Adjust) {
        persist(edits.reset(a, faceFor(a)))
    }

    /** Chọn khuôn mặt ở tab Làm đẹp (null = "Tất cả"): ghi lần chạm đang chờ trước, như khi chuyển ảnh (R4). */
    fun selectFace(face: Int?) {
        if (target != EditTarget.PHOTO || face == _face.value) return
        persist(edits.flush())
        edits.pressed()
        _face.value = face
        app.log("UI: làm đẹp chọn ${face?.let { "mặt ${it + 1}" } ?: "tất cả"} ảnh ${_photoId.value}")
    }

    /** Khuôn mặt mà thao tác trên [a] nhắm tới: chỉ mục làm đẹp, chỉ khi sửa ảnh, chỉ mặt có trong ảnh. */
    private fun faceFor(a: Adjust): Int? {
        if (a.scope != BeautyScope.FACE || target != EditTarget.PHOTO) return null
        val count = faceScan.value?.takeIf { it.photoId == _photoId.value }?.faceCount ?: 0
        return _face.value?.takeIf { it < count }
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
            if (photo != null && !EditorLogic.hasSceneEdit(photo)) _messages.tryEmit(app.getString(R.string.applied_to_scene))
        }
    }

    fun go(delta: Int) {
        val s = session.value ?: return
        val next = runCatching { EditorLogic.neighbor(s, target, _photoId.value, delta) }.getOrNull() ?: return
        persist(edits.flush()) // ghi cho ảnh hiện tại trước khi chuyển
        edits.pressed()
        transient.value = null
        _face.value = null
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
                val params = SessionOps.resolvedParams(s, pid)
                // Có làm đẹp: cần kết quả phân tích (chưa có thì phân tích trước); lỗi → vẫn Lưu không làm đẹp.
                val beauty = if (BeautyLogic.hasBeauty(params)) beautyForSave(pid, photo.file, params) else null
                val result = app.exporter().save(s, photo, params, beauty?.second, beauty?.first)
                repo.update(sessionId) { cur ->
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

    /** Cache trên đĩa → DONE ngay; chưa có → RUNNING rồi phân tích (DONE hoặc FAILED). Không ném lỗi. */
    private suspend fun scan(pid: String, file: String, emit: suspend (FaceScan) -> Unit) {
        val cached = app.analysis.cached(sessionId, pid)
        if (cached != null) {
            emit(FaceScan(pid, AnalysisStatus.DONE, cached))
            return
        }
        emit(FaceScan(pid, AnalysisStatus.RUNNING))
        // Vuốt qua nhiều ảnh chưa phân tích: chờ một chút để lần vuốt tiếp hủy trước khi bắt đầu phân tích (việc đã
        // bắt đầu chạy tiếp trong AnalysisRepository và xếp hàng trên luồng MediaPipe, làm chậm ảnh dừng lại).
        delay(SCAN_DELAY_MS)
        val r = try {
            app.analysis.get(sessionId, pid, File(app.store.sessionDir(sessionId), file))
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            app.log("Phân tích ảnh $pid lỗi: $t")
            null
        }
        emit(FaceScan(pid, if (r == null) AnalysisStatus.FAILED else AnalysisStatus.DONE, r))
    }

    /** Kế hoạch làm đẹp cho xem trước; null khi không có làm đẹp hoặc chưa/không có phân tích. Lỗi → null (log). */
    private fun planFor(inp: BeautyInputs): BeautyPlan? {
        val (analysis, mask) = inp.result ?: return null
        val p = EditParams(null, inp.values, inp.faces)
        if (!BeautyLogic.hasBeauty(p)) return null
        return try {
            BeautyPlanner.planWithMasks(analysis, masksFor(analysis, mask), mask, p)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            app.log("Dựng kế hoạch làm đẹp ảnh ${inp.photoId} lỗi: $t")
            null
        }
    }

    /**
     * Mặt nạ da dựng một lần cho mỗi kết quả phân tích và dùng lại trong mọi kế hoạch của ảnh đó, nên kéo thanh
     * không dựng lại mặt nạ và PreviewRenderer không tải lại texture mặt nạ (chỉ gọi từ `beautyFor`, tuần tự).
     */
    private fun masksFor(analysis: PhotoAnalysis, mask: CategoryMask): SkinMasks {
        masksCache?.let { (a, m, built) -> if (a === analysis && m === mask) return built }
        return SkinMask.build(mask, analysis.faces, analysis.imageW, analysis.imageH)
            .also { masksCache = Triple(analysis, mask, it) }
    }

    /** (khóa phân tích, kế hoạch) để Lưu có làm đẹp; null khi phân tích hoặc dựng kế hoạch lỗi (đã log). */
    private suspend fun beautyForSave(pid: String, file: String, params: EditParams): Pair<String, BeautyPlan>? {
        savingDetectIds.update { it + pid }
        return try {
            app.analysis.get(sessionId, pid, File(app.store.sessionDir(sessionId), file))?.let { (analysis, mask) ->
                withContext(Dispatchers.Default) { analysis.key to BeautyPlanner.plan(analysis, mask, params) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            app.log("Lưu ảnh $pid: không dựng được làm đẹp: $t")
            null
        } finally {
            savingDetectIds.update { it - pid }
        }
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

        /** Chờ trước khi phân tích ảnh chưa có cache (vuốt nhanh qua ảnh thì không phân tích). */
        const val SCAN_DELAY_MS = 400L

        /**
         * Lần chạm thứ hai phải chạm xuống trong doubleTapTimeout và nhả trong longPressTimeout (điều kiện của
         * detector), nên reset luôn tới trước khi hết thời gian này.
         */
        val TAP_COMMIT_DELAY_MS =
            (android.view.ViewConfiguration.getDoubleTapTimeout() + android.view.ViewConfiguration.getLongPressTimeout()).toLong()

        /** Dùng chung giữa các lần mở màn (Lưu vẫn chạy sau khi đóng màn). */
        val savingIds = MutableStateFlow<Set<String>>(emptySet())
        val savingDetectIds = MutableStateFlow<Set<String>>(emptySet())
    }
}
