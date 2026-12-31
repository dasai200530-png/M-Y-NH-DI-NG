package com.tetherlut.app.ui.editor

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import com.tetherlut.app.ai.AiFailure
import com.tetherlut.app.ai.BackgroundChoice
import com.tetherlut.app.ai.BackgroundRequest
import com.tetherlut.app.ai.BackgroundResult
import com.tetherlut.app.ai.CloudDecision
import com.tetherlut.app.ai.GateResult
import com.tetherlut.app.ai.RunToken
import com.tetherlut.app.ai.SuggestionRunner
import com.tetherlut.app.beauty.AnalysisStatus
import com.tetherlut.app.beauty.BeautyNeeds
import com.tetherlut.app.beauty.ClothesMask
import com.tetherlut.app.beauty.InpaintMask
import com.tetherlut.app.beauty.InpaintResult
import com.tetherlut.app.beauty.InpaintRunner
import com.tetherlut.app.beauty.PatchApplier
import com.tetherlut.app.beauty.PatchLayers
import com.tetherlut.app.beauty.RegionFiller
import com.tetherlut.app.media.ImageLoader
import com.tetherlut.app.render.RenderKeys
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.BeautyScope
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.PatchRef
import com.tetherlut.edit.PushStroke
import com.tetherlut.edit.RestoreDot
import com.tetherlut.edit.TextSearch
import com.tetherlut.edit.ai.GenerativeMode
import com.tetherlut.edit.ai.LutChoice
import com.tetherlut.edit.ai.SuggestionOption
import com.tetherlut.edit.beauty.BeautyPlan
import com.tetherlut.edit.beauty.BeautyPlanner
import com.tetherlut.edit.beauty.BodyWarpPlanner
import com.tetherlut.edit.beauty.sortedLeftToRight
import com.tetherlut.edit.beauty.CategoryMask
import com.tetherlut.edit.beauty.PersonMask
import com.tetherlut.edit.beauty.PhotoAnalysis
import com.tetherlut.edit.beauty.SkinMask
import com.tetherlut.edit.beauty.SkinMasks
import com.tetherlut.edit.effects.EffectPreset
import com.tetherlut.edit.effects.EffectPresets
import com.tetherlut.edit.lut.CubeLut
import com.tetherlut.edit.lut.LutEntry
import com.tetherlut.edit.lut.LutGroup
import com.tetherlut.edit.resolve
import com.tetherlut.edit.crop.PhotoCrop
import com.tetherlut.edit.effects.LocalMask
import com.tetherlut.edit.effects.LocalMath
import com.tetherlut.edit.session.ComboPart
import com.tetherlut.edit.session.Combos
import com.tetherlut.edit.session.NextPhoto
import com.tetherlut.edit.store.Recipe
import com.tetherlut.edit.session.EditTarget
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.session.SessionOps
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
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
            SessionOps.edit(s, target, photoId) { BeautyLogic.change(it, action.subject, action.adjust, action.value) }
        is SliderEdits.Action.Reset ->
            if (BeautyLogic.isOverridden(s, target, photoId, action.subject, action.adjust)) {
                SessionOps.edit(s, target, photoId) { BeautyLogic.change(it, action.subject, action.adjust, null) }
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
        EditTarget.SESSION -> "Sửa combo cả buổi"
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

/** Ghi chú trạng thái dáng người ở mục "Dáng". */
enum class BodyNote { NONE, DETECTING, FAILED_SCAN, FAILED_BODIES, NO_BODIES, SIDE }

/** Logic thuần của tab Làm đẹp: thanh chung ("Tất cả", `face == null`) hoặc theo khuôn mặt (0-based). */
object BeautyLogic {
    /**
     * Báo "Mặt nghiêng – không bóp mặt" khi mặt đang chọn nghiêng, hoặc ở "Tất cả" ([selected] null) khi mọi mặt
     * đều nghiêng. [turned] = mặt k nghiêng ([FaceScan.turnedFaces]).
     */
    fun showTurnedNotice(turned: List<Boolean>, selected: Int?): Boolean =
        if (selected != null) turned.getOrElse(selected) { false } else turned.isNotEmpty() && turned.all { it }

    /**
     * Chỉ số đối tượng mà thao tác trên [a] nhắm tới: mặt đang chọn ([face]) cho mục FACE, người đang chọn ([person])
     * cho mục PERSON; mục toàn ảnh và mục màu luôn null (áp cho cả ảnh).
     */
    fun subject(a: Adjust, face: Int?, person: Int?): Int? = when (a.scope) {
        BeautyScope.FACE -> face
        BeautyScope.PERSON -> person
        else -> null
    }

    /**
     * Giá trị thanh tới bậc đang sửa; khi chọn một đối tượng ([subject]: mặt cho mục FACE, người cho mục PERSON) là
     * giá trị hiệu lực của nó (`forFace` / `forPerson`).
     */
    fun sliderValue(s: Session, target: EditTarget, photoId: String, subject: Int?, a: Adjust): Float {
        val p = EditorLogic.params(s, target, photoId)
        return when {
            subject == null -> p[a]
            a.scope == BeautyScope.PERSON -> p.forPerson(subject, a)
            else -> p.forFace(subject, a)
        }
    }

    /** Bậc đang sửa đặt mục này (chung), hoặc đối tượng [subject] của bậc đó đè mục này. */
    fun isOverridden(s: Session, target: EditTarget, photoId: String, subject: Int?, a: Adjust): Boolean {
        val layer = EditorLogic.layerOf(s, target, photoId)
        return when {
            subject == null -> a in layer.values
            a.scope == BeautyScope.PERSON -> layer.people[subject]?.containsKey(a) == true
            else -> layer.faces[subject]?.containsKey(a) == true
        }
    }

    /** Thanh tác động lên khuôn mặt bị khóa khi ảnh không có mặt nào; Mịn da/Đều màu/Trắng da luôn mở (da cơ thể). */
    fun faceEnabled(a: Adjust, faceCount: Int): Boolean =
        a == Adjust.SKIN_SMOOTH || a == Adjust.SKIN_EVEN || a == Adjust.SKIN_WHITEN || faceCount > 0

    /**
     * Đặt ([v] khác null) hoặc bỏ ([v] null) mục [a]: chung khi `subject == null`, ngược lại cho riêng mặt (mục FACE)
     * hoặc người (mục PERSON) số [subject].
     */
    fun change(layer: EditLayer, subject: Int?, a: Adjust, v: Float?): EditLayer = when {
        subject == null && v != null -> layer.with(a, v)
        subject == null -> layer.without(a)
        a.scope == BeautyScope.PERSON && v != null -> layer.withPerson(subject, a, v)
        a.scope == BeautyScope.PERSON -> layer.withoutPerson(subject, a)
        v != null -> layer.withFace(subject, a, v)
        else -> layer.withoutFace(subject, a)
    }

    fun hasBeauty(p: EditParams): Boolean = RenderKeys.hasBeauty(p)

    /**
     * Ghi chú của mục "Dáng" cho [scan] (null = chưa mở ảnh) và người đang chọn [selected]: đang nhận diện chỉ khi
     * phân tích đang chạy hoặc đang lấy dáng ([FaceScan.bodiesPending]); kết quả chưa có dáng mà không còn chạy →
     * [BodyNote.FAILED_BODIES].
     */
    fun bodyNote(scan: FaceScan?, selected: Int?): BodyNote = when {
        scan == null -> BodyNote.NONE
        scan.status == AnalysisStatus.FAILED -> BodyNote.FAILED_SCAN
        scan.status == AnalysisStatus.RUNNING || scan.bodiesPending -> BodyNote.DETECTING
        !scan.bodiesAnalyzed -> BodyNote.FAILED_BODIES
        scan.bodyCount == 0 -> BodyNote.NO_BODIES
        showTurnedNotice(scan.sidePoses, selected) -> BodyNote.SIDE
        else -> BodyNote.NONE
    }

    /** Thanh Thon người/eo/tay (theo người) khóa khi không có dáng người dùng được; Kéo chân/Là áo không phụ thuộc. */
    fun bodySlidersEnabled(note: BodyNote): Boolean =
        note != BodyNote.FAILED_SCAN && note != BodyNote.FAILED_BODIES && note != BodyNote.NO_BODIES
}

/** Trạng thái phân tích khuôn mặt của ảnh [photoId] đang mở ([result] có khi [status] = DONE). */
data class FaceScan(
    val photoId: String,
    val status: AnalysisStatus,
    val result: Pair<PhotoAnalysis, CategoryMask>? = null,
    /** Đang lấy dáng người cho ảnh đã có kết quả v1 (chỉ đúng trong lúc `get(needBodies = true)` chạy). */
    val bodiesPending: Boolean = false,
) {
    val faceCount: Int get() = result?.first?.faces?.size ?: 0

    /** Mặt k nghiêng (không bóp mặt, `FaceData.isFrontal` sai) theo thứ tự trái→phải; rỗng khi chưa có kết quả. */
    val turnedFaces: List<Boolean>
        get() = result?.first?.let { a -> a.faces.map { !it.isFrontal(a.imageW, a.imageH) } }.orEmpty()

    /** Số người (dáng) đã phát hiện, đánh số trái→phải; 0 khi chưa có kết quả v2 hoặc không thấy ai. */
    val bodyCount: Int get() = result?.first?.bodies?.size ?: 0

    /** Kết quả đã có phần dáng người (phân tích v2); bản v1 cũ chưa biết có ai không. */
    val bodiesAnalyzed: Boolean get() = (result?.first?.version ?: 0) >= PhotoAnalysis.CURRENT_VERSION

    /** Người k nghiêng ([BodyWarpPlanner.isSidePose]: không bóp thân), thứ tự trái→phải; rỗng khi chưa có kết quả. */
    val sidePoses: List<Boolean>
        get() = result?.first?.let { a -> a.bodies.sortedLeftToRight().map { BodyWarpPlanner.isSidePose(it, a.imageW, a.imageH) } }.orEmpty()
}

/** Kế hoạch làm đẹp đã dựng cho ảnh [photoId] (null = không làm đẹp). */
class BeautyFor(val photoId: String, val plan: BeautyPlan?)

/**
 * Ảnh xem trước (~2400 px) và bản nhỏ (~160 px) để dựng ảnh thu nhỏ của dải LUT; cả hai đã dán mảnh vá
 * ([patchKey] = các id mảnh theo thứ tự, "" khi không có).
 */
class PreviewImage(val photoId: String, val full: Bitmap, val small: Bitmap, val patchKey: String = "")

/** Khóa của ảnh xem trước: đổi (ảnh khác, tệp khác hoặc danh sách mảnh vá khác) thì nạp lại ảnh. */
private data class PreviewKey(val photoId: String, val file: String, val patches: List<PatchRef>)

/**
 * Thông số đưa vào PreviewRenderer kèm LUT đã nạp (null = không LUT hoặc LUT đã bị xóa) và kế hoạch làm đẹp.
 * [beauty] giữ nguyên đối tượng khi chỉ đổi màu, nên PreviewRenderer không chạy lại lượt làm đẹp.
 * [person] = mặt nạ người cho Xóa phông (chỉ khi `BG_BLUR ≠ 0` và phân tích xong; cùng đối tượng cho tới khi phân tích
 * hoặc kế hoạch đổi, nên PreviewRenderer không dựng lại bản nhỏ); [analysisFailed] = phân tích ảnh này lỗi.
 */
data class PreviewState(
    val params: EditParams,
    val lut: CubeLut?,
    val beauty: BeautyFor? = null,
    val person: PersonMask? = null,
    val analysisFailed: Boolean = false,
    val analysisDone: Boolean = false,
)

/**
 * Đầu vào của kế hoạch làm đẹp: chỉ phần làm đẹp của thông số hiệu lực ([params]: giá trị làm đẹp, theo mặt, theo
 * người, điểm bắt đầu chân, nét đẩy, chấm khôi phục; không có màu/LUT/mảnh vá) và kết quả phân tích của ảnh.
 */
private data class BeautyInputs(
    val photoId: String,
    val params: EditParams,
    val result: Pair<PhotoAnalysis, CategoryMask>?,
)

/** Chỉ phần của [p] mà kế hoạch làm đẹp đọc, để đổi màu không dựng lại kế hoạch. */
private fun beautyPart(p: EditParams): EditParams = EditParams(
    null, Adjust.beauty.associateWith { p[it] }, p.faces, p.people, p.legStart, p.pushes, p.restores,
)

enum class AiRun { SUGGEST, ALL, FILL, BACKGROUND }

/** Việc đang làm của "Đổi nền": nhận diện người (phân tích) rồi dựng/hòa nền. */
enum class BgPhase { PERSON, COMPOSE }

/** Một lần "AI thành phẩm" đang chờ xác nhận giới hạn: chế độ và mặt nạ (lưới ảnh xem trước). */
class PendingFill(val mode: GenerativeMode, val mask: InpaintMask)

/** Một lần "Đổi nền + ☁ Hòa ánh sáng" đang chờ xác nhận giới hạn. */
class PendingBackground(val choice: BackgroundChoice)

/** Mảnh vá AI thành phẩm vừa thêm vào ảnh [photoId] (để "So sánh" và "Bỏ"). */
data class LastFill(val photoId: String, val patchId: String)

/** Hộp thoại "Đã dùng X/Y lượt trong tháng. Vẫn gọi?" đang chờ; nhớ việc để chạy tiếp khi bấm "Vẫn gọi". */
data class LimitAsk(
    val used: Int,
    val limit: Int,
    val all: Boolean,
    val clothes: Boolean,
    val fill: PendingFill? = null,
    val background: PendingBackground? = null,
    /** Hỏi giữa "AI làm hết", trước lần gọi quần áo; trả lời qua [EditorViewModel.confirmLimit]/[EditorViewModel.dismissLimit]. */
    val step: Boolean = false,
)

/** Trạng thái tab AI: thẻ phương án của ảnh [photoId] (chụp `base` lúc bấm nút), thẻ đang áp, việc đang chạy. */
data class AiUi(
    val photoId: String? = null,
    val base: EditLayer? = null,
    val options: List<SuggestionOption> = emptyList(),
    val applied: Int? = null,
    val running: AiRun? = null,
    val limitAsk: LimitAsk? = null,
    val lastFill: LastFill? = null,
    val bgPhase: BgPhase? = null,
    /** Ô "☁ Hòa ánh sáng nền": dùng một lần, tự bỏ tick sau mỗi lần đổi nền và khi đổi ảnh (`go` dựng lại AiUi). */
    val bgCloud: Boolean = false,
) {
    /** Bắt đầu một lần đổi nền (thành công, lỗi hay hủy đều đã dùng hết lượt tick). */
    fun backgroundStarted(): AiUi = copy(running = AiRun.BACKGROUND, bgPhase = BgPhase.PERSON, bgCloud = false)
}

data class LutSnapshot(val groups: List<LutGroup>, val entries: List<LutEntry>)

class EditorViewModel(application: Application, private val savedState: SavedStateHandle) :
    AndroidViewModel(application), EditSliders, LocalEdits {
    private val app = application as TetherApp
    private val repo = app.repository
    val sessionId: String = checkNotNull(savedState["sessionId"])
    val target: EditTarget = savedState.get<String>("target")
        ?.let { name -> EditTarget.entries.firstOrNull { it.name == name } } ?: EditTarget.PHOTO

    private val safe = CoroutineExceptionHandler { _, e -> app.log("Màn sửa ảnh: lỗi ${e::class.java.simpleName}") }

    val session: StateFlow<Session?> = repo.observe(sessionId)

    private val _photoId = MutableStateFlow<String>(checkNotNull(savedState["photoId"]))
    val photoId: StateFlow<String> = _photoId.asStateFlow()

    /** Lớp tạm của bậc đang sửa trong lúc kéo thanh (chỉ cho xem trước, chưa ghi file). */
    private val transient = MutableStateFlow<EditLayer?>(null)
    private val edits = SliderEdits()

    /** Mục "Dáng" của màn sửa đang mở (Task 8 gọi [setBodiesSectionOpen]): cần dáng người dù chưa có giá trị. */
    private val _bodiesSectionOpen = MutableStateFlow(false)

    /**
     * Ảnh đã cần dáng người trong lần mở màn này (R5: [BeautyNeeds.needBodies], hoặc mục "Dáng" đã mở). Chỉ tăng:
     * kéo thanh về 0 không làm quét lại ảnh, nên kế hoạch không bị dựng lại vô ích.
     */
    private val bodiesLatched = MutableStateFlow<Set<String>>(emptySet())

    /** Ảnh đã mở trong lần mở màn này (dọn mảnh vá không dùng khi đóng). */
    private val visited = LinkedHashSet<String>()

    private val _person = MutableStateFlow<Int?>(null)

    /** Người đang chọn ở mục "Dáng" (null = "Tất cả"), 0-based trái→phải; chỉ dùng khi sửa ảnh. */
    val person: StateFlow<Int?> = _person.asStateFlow()

    private val _inpaintProgress = MutableStateFlow<Float?>(null)

    /** Tiến độ xóa vật thể 0..1; null = không chạy. */
    val inpaintProgress: StateFlow<Float?> = _inpaintProgress.asStateFlow()
    private var inpaintJob: Job? = null

    private val _luts = MutableStateFlow<LutSnapshot?>(null)
    /** null khi thư viện LUT chưa nạp xong. */
    val luts: StateFlow<LutSnapshot?> = _luts.asStateFlow()

    private val _colorMatching = MutableStateFlow(false)

    /** Đang bắt chước màu từ ảnh mẫu (hiện vòng quay trên nút). */
    val colorMatching: StateFlow<Boolean> = _colorMatching.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _patchAdded = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** Id mảnh vá vừa được ghi vào lớp ảnh sau một lần xóa vật thể thành công. */
    val patchAdded: SharedFlow<String> = _patchAdded.asSharedFlow()

    private val _previewError = MutableStateFlow<String?>(null)
    val previewError: StateFlow<String?> = _previewError.asStateFlow()

    /** Ảnh đang Lưu (Lưu chạy ở scope của app nên tiếp tục khi rời màn hình). */
    val saving: StateFlow<Set<String>> = PhotoSaving.savingIds.asStateFlow()

    /** Ảnh đang Lưu mà đang chờ kết quả phân tích khuôn mặt (để làm đẹp) trước khi xuất. */
    val savingDetect: StateFlow<Set<String>> = PhotoSaving.savingDetectIds.asStateFlow()

    /** Id mảnh vá AI đang bị ẩn khỏi xem trước trong lúc giữ "So sánh trước/sau" (null = hiện đủ). */
    private val _compareHide = MutableStateFlow<String?>(null)

    /** "Trước / Sau" đang hiện ảnh gốc: ẩn mọi mảnh vá (chấm mụn, xóa vật, đổi nền), không chỉ màu và làm đẹp. */
    private val _showOriginal = MutableStateFlow(false)

    fun showOriginal(on: Boolean) {
        _showOriginal.value = on
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val preview: StateFlow<PreviewImage?> = combine(_photoId, session, _compareHide, _showOriginal) { pid, s, hide, original ->
        s?.photos?.get(pid)?.file?.let {
            PreviewKey(pid, it, if (original) emptyList() else patchesOf(s, pid).filter { p -> p.id != hide })
        }
    }
        .distinctUntilChanged()
        .mapLatest { key -> key?.let { loadPreview(it, File(app.store.sessionDir(sessionId), it.file)) } }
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
    private val rawScan: StateFlow<FaceScan?> = combine(_photoId, session, bodiesLatched) { pid, s, latched ->
        s?.photos?.get(pid)?.file?.let { Triple(pid, it, pid in latched) }
    }
        .distinctUntilChanged()
        .transformLatest { key ->
            if (key == null) {
                emit(null)
            } else {
                scan(key.first, key.second, key.third) { emit(it) }
            }
        }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Ảnh vừa mở mục "Dáng" khi mới có v1: đặt đồng bộ để không nháy "Không phân tích được dáng người" (M13). */
    private val bodyPending = MutableStateFlow<Set<String>>(emptySet())

    /** [rawScan] cộng cờ [bodyPending] (đặt đồng bộ khi mở mục "Dáng", xóa khi lần lấy dáng kết thúc). */
    val faceScan: StateFlow<FaceScan?> = combine(rawScan, bodyPending) { s, pending ->
        if (s != null && s.photoId in pending && s.result != null && !s.bodiesAnalyzed && !s.bodiesPending) s.copy(bodiesPending = true) else s
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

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
        BeautyInputs(pid, beautyPart(p), scan?.takeIf { it.photoId == pid }?.result)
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
    val previewState: StateFlow<PreviewState?> = combine(params.filterNotNull(), loadedLut, beautyFor, faceScan) { p, (id, lut), b, scan ->
        if (p.lutId != id) return@combine null
        val mine = scan?.takeIf { it.photoId == b.photoId }
        val person = if (p[Adjust.BG_BLUR] != 0f) mine?.result?.let { (a, m) -> personFor(a, m, b.plan) } else null
        PreviewState(p, lut, b, person, analysisFailed = mine?.status == AnalysisStatus.FAILED, analysisDone = mine?.result != null)
    }.filterNotNull().stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * Có người trong ảnh để xóa phông: null = chưa biết (phân tích chưa xong, hoặc Xóa phông đang 0); false = phân tích
     * xong mà không có người, hoặc phân tích lỗi (Xóa phông bị bỏ qua, màn hình hiện gợi ý).
     */
    val bgBlurHasPerson: StateFlow<Boolean?> = previewState
        .map { st ->
            when {
                st == null || st.params[Adjust.BG_BLUR] == 0f -> null
                st.person != null -> true
                st.analysisFailed || st.analysisDone -> false
                else -> null
            }
        }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    @Volatile private var personCache: Triple<Pair<PhotoAnalysis, CategoryMask>, Any?, PersonMask?>? = null

    /**
     * Mặt nạ người của (phân tích, kế hoạch), dùng lại cùng một đối tượng khi chúng không đổi: PreviewRenderer so
     * sánh theo đối tượng nên không dựng lại bản nhỏ vô ích. Chỉ khác khi kế hoạch có mặt nạ da khác.
     */
    private fun personFor(analysis: PhotoAnalysis, mask: CategoryMask, plan: BeautyPlan?): PersonMask? {
        val source: Any? = plan?.masks
        personCache?.let { (k, src, built) -> if (k.first === analysis && k.second === mask && src === source) return built }
        return BeautyNeeds.personMask(plan, analysis, mask).also { personCache = Triple(analysis to mask, source, it) }
    }

    /**
     * Câu gợi ý của Kéo chân ("Không đủ khoảng trống dưới chân để kéo") khi kế hoạch hiện tại bị chặn; null khi không.
     */
    val legHint: StateFlow<String?> = previewState
        .map { it?.beauty?.plan?.let { plan -> BeautyPlanner.legHint(plan) } }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val thumbCache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 16).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val thumbGate = Mutex()
    @Volatile private var lastThumbError: String? = null

    init {
        visited += _photoId.value
        viewModelScope.launch(safe) { repo.load() }
        refreshLuts()
        viewModelScope.launch(safe) { app.network.online.collect { refreshGate() } }
        // R5: cần dáng người khi có giá trị PERSON / Kéo chân (chưa có điểm bắt đầu) ở thông số hiệu lực, hoặc mục "Dáng" mở.
        viewModelScope.launch(safe) {
            combine(paramsFor.filterNotNull(), _bodiesSectionOpen) { (pid, p), open ->
                pid.takeIf { BeautyNeeds.needBodies(p, open) }
            }.filterNotNull().collect { pid -> bodiesLatched.update { it + pid } }
        }
    }

    /** Mục "Dáng" mở/đóng: mở thì cần dáng người của ảnh đang xem (phân tích v2 nếu ảnh mới có v1). */
    fun setBodiesSectionOpen(open: Boolean) {
        if (open) {
            val pid = _photoId.value
            val s = rawScan.value
            // Đồng bộ, trước khi quét lại chạy: ảnh v1 hiện "Đang nhận diện dáng người…" ngay.
            // Chỉ khi quét lại thật sự sắp chạy (ảnh chưa chốt cần dáng); đã chốt mà vẫn v1 = lần thử trước đã hỏng.
            if (s != null && s.photoId == pid && s.result != null && !s.bodiesAnalyzed && pid !in bodiesLatched.value) {
                bodyPending.update { it + pid }
            }
        }
        _bodiesSectionOpen.value = open
    }

    fun refreshLuts() {
        viewModelScope.launch(safe + Dispatchers.IO) {
            _luts.value = app.withLuts { LutSnapshot(it.groups, it.entries) }
        }
    }

    fun lutEntry(id: String): LutEntry? = _luts.value?.entries?.firstOrNull { it.id == id }

    /** Ngón tay chạm xuống một thanh (detector, trước Slider). */
    override fun sliderPressed() = edits.pressed()

    /** Nhả một lần chạm đứng yên trên thanh (detector, trước khi Slider báo giá trị). */
    override fun sliderTapped() = edits.tapReleased()

    /** Kéo thanh: chỉ cập nhật xem trước. */
    override fun drag(a: Adjust, v: Float) {
        val face = subjectFor(a)
        if (!edits.change(a, v, face)) return
        val s = session.value ?: return
        val pid = _photoId.value
        val base = transient.value ?: runCatching { EditorLogic.layerOf(s, target, pid) }.getOrNull() ?: return
        transient.value = BeautyLogic.change(base, face, a, v)
    }

    /** Thả tay: ghi file và đẩy lịch sử một lần (R2); lần chạm đơn được ghi trễ để chạm 2 lần hủy được. */
    override fun commitDrag() {
        persist(edits.finish())
    }

    /** Chạm 2 lần: bỏ mục ở bậc này (hoặc của khuôn mặt đang chọn); hủy lần ghi của lần chạm đầu. */
    override fun reset(a: Adjust) {
        persist(edits.reset(a, subjectFor(a)))
    }

    /** Chọn khuôn mặt ở tab Làm đẹp (null = "Tất cả"): ghi lần chạm đang chờ trước, như khi chuyển ảnh (R4). */
    fun selectFace(face: Int?) {
        if (target != EditTarget.PHOTO || face == _face.value) return
        persist(edits.flush())
        edits.pressed()
        _face.value = face
        app.log("UI: làm đẹp chọn ${face?.let { "mặt ${it + 1}" } ?: "tất cả"} ảnh ${_photoId.value}")
    }

    /** Chọn người ở mục "Dáng" (null = "Tất cả"): như [selectFace] (ghi lần chạm đang chờ trước). */
    fun selectPerson(person: Int?) {
        if (target != EditTarget.PHOTO || person == _person.value) return
        persist(edits.flush())
        edits.pressed()
        _person.value = person
        app.log("UI: dáng chọn ${person?.let { "người ${it + 1}" } ?: "tất cả"} ảnh ${_photoId.value}")
    }

    /**
     * Đối tượng mà thao tác trên [a] nhắm tới (xem [BeautyLogic.subject]): mặt đang chọn cho mục FACE, người đang
     * chọn cho mục PERSON; chỉ khi sửa ảnh và chỉ đối tượng có trong ảnh. Mục toàn ảnh/màu → null.
     */
    private fun subjectFor(a: Adjust): Int? {
        if (target != EditTarget.PHOTO) return null
        val scan = faceScan.value?.takeIf { it.photoId == _photoId.value }
        val subject = BeautyLogic.subject(a, _face.value, _person.value) ?: return null
        val count = if (a.scope == BeautyScope.PERSON) scan?.bodyCount ?: 0 else scan?.faceCount ?: 0
        return subject.takeIf { it < count }
    }

    /** `null` = "Theo bậc trên": bỏ LUT của bậc này. */
    fun setLut(ref: LutRef?) = edit("chọn LUT ${ref ?: "theo bậc trên"}") { it.withLut(ref) }

    /**
     * Bắt chước màu từ ảnh mẫu [referenceUri] (Photo Picker): nướng LUT từ màu hai ảnh, nhập vào nhóm "Từ ảnh mẫu" và
     * áp lên ảnh đang sửa (LUT + cường độ 100 = một bước hoàn tác). Chạy nền ([colorMatching]); lỗi → thông báo,
     * ảnh không đổi. Một lần một việc.
     */
    fun matchColor(referenceUri: Uri, name: String) {
        if (_colorMatching.value) return
        val pid = _photoId.value
        val photo = session.value?.photos?.get(pid) ?: return
        val original = File(app.store.sessionDir(sessionId), photo.file)
        _colorMatching.value = true
        app.log("UI: bắt chước màu ảnh $pid")
        viewModelScope.launch(safe + Dispatchers.IO) {
            try {
                val flow = ColorMatchFlow(
                    decodeCurrent = { ImageLoader.decodeArgb(original, COLOR_MATCH_EDGE) },
                    library = { app.withLuts { it } },
                    apply = { entry ->
                        val snap = app.withLuts { LutSnapshot(it.groups, it.entries) }
                        // SliderEdits và lịch sử chỉ được chạm từ Main.
                        withContext(Dispatchers.Main) {
                            _luts.value = snap
                            if (_photoId.value != pid) return@withContext // đã chuyển ảnh: LUT vẫn nằm trong thư viện
                            change("bắt chước màu LUT ${entry.name} ảnh $pid") {
                                SessionOps.edit(it, target, pid) { layer -> layer.withMatchedLut(entry.id) }
                            }
                        }
                    },
                    log = app::log,
                )
                val message = when (flow.run({ ImageLoader.decodeArgb(app.contentResolver, referenceUri, COLOR_MATCH_EDGE) }, name)) {
                    is ColorMatchResult.Done -> null
                    ColorMatchResult.ReferenceUnreadable -> app.getString(R.string.color_match_ref_unreadable)
                    ColorMatchResult.CurrentUnreadable -> app.getString(R.string.preview_load_failed)
                    ColorMatchResult.LibraryFailed -> app.getString(R.string.color_match_failed)
                }
                message?.let { _messages.tryEmit(it) }
            } finally {
                _colorMatching.value = false
            }
        }
    }

    /** Bỏ mọi thanh HSL ở bậc đang sửa: một mục lịch sử. */
    fun resetHsl() = edit("đặt lại HSL") { layer -> Adjust.hsl.fold(layer) { acc, a -> acc.without(a) } }

    /** Chạm một nhóm hiệu ứng sẵn: một mục lịch sử ở bậc đang sửa (giữ Xóa phông, xem `EffectPresets.apply`). */
    fun applyEffectPreset(preset: EffectPreset) = edit("nhóm hiệu ứng ${preset.nameVi}") { EffectPresets.apply(it, preset) }

    // ---- Tab AI (Task 6) ----

    private val suggestionRunner by lazy {
        SuggestionRunner(app.cloudGate, app.gemini, { app.aiStore.config() }, SuggestionRunner::thumbnail)
    }
    private var aiJob: Job? = null
    private val aiRuns = RunToken()
    private val _ai = MutableStateFlow(AiUi())

    /** Thẻ phương án AI của ảnh đang mở và việc đang chạy. */
    val ai: StateFlow<AiUi> = _ai.asStateFlow()

    private val _gate = MutableStateFlow<GateResult?>(null)

    /** Kết quả cổng cloud (null = chưa kiểm). Kiểm ngoài luồng chính: giải mã Keystore mỗi lần gọi. */
    val gate: StateFlow<GateResult?> = _gate.asStateFlow()

    private val _aiMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)

    /** Lỗi AI hiện bằng snackbar. */
    val aiMessages: SharedFlow<String> = _aiMessages.asSharedFlow()

    /** Bước "Là phẳng quần áo bằng cloud" của "AI làm hết" (chỉ chạy khi thợ đã tick ô trong hộp xác nhận). */
    var clothesStep: (suspend () -> Result<Unit>)? = { clothesStepRun() }

    /** Gọi khi tab AI hiện, khi màn sửa tiếp tục, khi mạng đổi và sau mỗi lần gọi cloud. */
    fun refreshGate() {
        viewModelScope.launch(safe + Dispatchers.IO) { _gate.value = app.cloudGate.check() }
    }

    fun aiSuggest() = startAi(all = false, clothes = false, confirmedLimit = false)

    fun aiAll(clothes: Boolean) = startAi(all = true, clothes = clothes && clothesStep != null, confirmedLimit = false)

    /** "Vẫn gọi" sau hộp thoại chạm giới hạn tháng. */
    fun confirmLimit() {
        val ask = _ai.value.limitAsk ?: return
        _ai.update { it.copy(limitAsk = null) }
        if (ask.step) {
            clothesAnswer?.complete(true)
            return
        }
        ask.background?.let {
            startBackground(it.choice, cloud = true, confirmedLimit = true)
            return
        }
        val fill = ask.fill
        if (fill != null) startFill(fill.mode, fill.mask, confirmedLimit = true) else startAi(ask.all, ask.clothes, confirmedLimit = true)
    }

    fun dismissLimit() {
        val step = _ai.value.limitAsk?.step == true
        _ai.update { it.copy(limitAsk = null) }
        if (step) clothesAnswer?.complete(false)
    }

    /** Câu trả lời của hộp thoại giới hạn cho bước quần áo của "AI làm hết" (null khi không chờ). */
    @Volatile private var clothesAnswer: CompletableDeferred<Boolean>? = null

    fun cancelAi() {
        aiRuns.invalidate() // bỏ mọi kết quả muộn của lượt này
        aiJob?.cancel() // ngắt kết nối
        _ai.update { it.copy(running = null) } // nhả vòng quay ngay
    }

    private fun startAi(all: Boolean, clothes: Boolean, confirmedLimit: Boolean) {
        if (_ai.value.running != null) return
        val pid = _photoId.value
        val photo = session.value?.photos?.get(pid) ?: return
        val original = File(app.store.sessionDir(sessionId), photo.file)
        val kind = if (all) AiRun.ALL else AiRun.SUGGEST
        val token = aiRuns.begin()
        _ai.update { it.copy(running = kind) }
        val flushed = persist(edits.flush()) // lần chạm thanh đang chờ ghi vào `base`
        aiJob = viewModelScope.launch(safe) {
            try {
                flushed?.join()
                val base = session.value?.photos?.get(pid)?.layer ?: return@launch
                val gateNow = withContext(Dispatchers.IO) { app.cloudGate.check() }
                _gate.value = gateNow
                if (!aiRuns.isCurrent(token)) return@launch
                if (gateNow is GateResult.OverLimit && !confirmedLimit) {
                    _ai.update { it.copy(limitAsk = LimitAsk(gateNow.used, gateNow.limit, all, clothes)) }
                    return@launch
                }
                // Thẻ cũ thuộc `base` cũ: bỏ trước khi gọi để không áp nhầm.
                _ai.update { it.copy(photoId = pid, base = base, options = emptyList(), applied = null) }
                app.log("UI: AI ${if (all) "làm hết" else "gợi ý"} ảnh $pid")
                val result = suggestionRunner.suggest(original, lutChoices())
                if (!aiRuns.isCurrent(token)) return@launch
                result.onFailure { _aiMessages.tryEmit(SuggestionRunner.messageOf(it)) }
                val options = result.getOrNull() ?: return@launch
                _ai.update { it.copy(options = options) }
                if (all) {
                    applyOption(pid, base, options, 0)
                    val step = clothesStep
                    if (clothes && step != null && aiRuns.isCurrent(token)) {
                        step().onFailure { _aiMessages.tryEmit(SuggestionRunner.messageOf(it)) }
                    }
                }
            } finally {
                // Chỉ lượt hiện hành được đụng trạng thái: lượt đã hủy/đổi ảnh không xóa `running` của lượt sau.
                if (aiRuns.isCurrent(token)) _ai.update { it.copy(running = null) }
                refreshGate()
            }
        }
    }

    private fun lutChoices(): List<LutChoice> {
        val snap = _luts.value ?: return emptyList()
        val names = snap.groups.associate { it.id to it.name }
        return EditorLogic.stripEntries(snap.entries, null, "").map { LutChoice(it.id, it.name, names[it.groupId].orEmpty()) }
    }

    /** Chạm thẻ [index]: áp lên LỚP ẢNH của ảnh đã hỏi, từ `base` đã chụp (không cộng dồn); một bước lịch sử. */
    fun aiApply(index: Int) {
        val st = _ai.value
        val pid = st.photoId ?: return
        val base = st.base ?: return
        if (pid != _photoId.value || st.running != null) return
        viewModelScope.launch(safe) { applyOption(pid, base, st.options, index) }
    }

    private suspend fun applyOption(pid: String, base: EditLayer, options: List<SuggestionOption>, index: Int) {
        val option = options.getOrNull(index) ?: return
        persist(edits.flush())?.join() // lần chạm thanh đang chờ ghi trước, giữ đúng thứ tự lịch sử
        app.log("UI: áp gợi ý AI ${index + 1} ảnh $pid")
        repo.update(sessionId) { SessionOps.applySuggestion(it, pid, base, option) }
        _ai.update { if (it.photoId == pid) it.copy(applied = index) else it }
    }

    /**
     * "Bỏ gợi ý": MỘT bước lịch sử mới trả giá trị chỉnh và LUT của `base` lên lớp ảnh HIỆN TẠI (giữ mảnh vá, nét cọ
     * thêm sau đó; vẫn hoàn tác được); chạm nhiều thẻ đã tạo nhiều bước nên một lần hoàn tác sẽ không về đúng `base`.
     */
    fun aiDiscard() {
        val st = _ai.value
        val pid = st.photoId ?: return
        val base = st.base ?: return
        if (pid != _photoId.value || st.applied == null) return
        _ai.update { it.copy(applied = null) }
        viewModelScope.launch(safe) {
            persist(edits.flush())?.join()
            app.log("UI: bỏ gợi ý AI ảnh $pid")
            repo.update(sessionId) { s -> SessionOps.discardSuggestion(s, pid, base) }
        }
    }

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

    /** Ghi khung cắt + góc xoay thẳng của ảnh thành một mục lịch sử (khung cả ảnh, góc 0 = bỏ cắt). */
    fun setCrop(crop: PhotoCrop) {
        if (target != EditTarget.PHOTO) return
        edit("cắt ảnh ${crop.key}") { it.copy(crop = crop.takeUnless { c -> c.isIdentity }) }
    }

    // --- Chỉnh cục bộ (hình có sẵn hoặc tự vẽ; chỉ ở bậc ảnh) ---

    /** Kéo tay cầm hoặc thanh của vùng [index]: chỉ xem trước (lớp tạm), chưa ghi lịch sử. */
    override fun dragLocal(index: Int, mask: LocalMask) {
        if (target != EditTarget.PHOTO) return
        val s = session.value ?: return
        val pid = _photoId.value
        val base = transient.value ?: runCatching { EditorLogic.layerOf(s, target, pid) }.getOrNull() ?: return
        // Vùng đang thấy có thể là của combo cả buổi, không nằm trong lớp của ảnh.
        val now = base.locals.ifEmpty { runCatching { SessionOps.resolvedParams(s, pid).locals }.getOrDefault(emptyList()) }
        if (index !in now.indices) return
        transient.value = base.copy(locals = now.toMutableList().also { it[index] = mask.clamped() })
    }

    /** Thả tay: ghi vùng [index] một lần vào lịch sử. */
    override fun commitLocal(index: Int, mask: LocalMask) = commitLocals("sửa vùng ${index + 1}") { ls ->
        if (index in ls.indices) ls.toMutableList().also { it[index] = mask.clamped() } else ls
    }

    /** Thêm một vùng (bỏ qua khi đã đủ [LocalMath.MAX_LOCALS]). */
    override fun addLocal(mask: LocalMask) = commitLocals("thêm vùng ${mask.kind}") { ls ->
        if (ls.size >= LocalMath.MAX_LOCALS) ls else ls + mask.clamped()
    }

    override fun removeLocal(index: Int) = commitLocals("bỏ vùng ${index + 1}") { ls -> ls.filterIndexed { i, _ -> i != index } }

    private fun commitLocals(what: String, f: (List<LocalMask>) -> List<LocalMask>) {
        if (target != EditTarget.PHOTO) return
        persist(edits.flush()) // lần chạm thanh đang chờ ghi trước, giữ đúng thứ tự lịch sử
        val pid = _photoId.value
        val layer = transient.value
        app.log("UI: sửa PHOTO $what ảnh $pid")
        viewModelScope.launch(safe) {
            try {
                repo.update(sessionId) { SessionOps.editLocals(it, pid, f) }
            } finally {
                transient.compareAndSet(layer, null)
            }
        }
    }

    // --- Combo (bộ chỉnh lưu sẵn, cùng kho với combo cả buổi) ---

    private val _combos = MutableStateFlow<List<Recipe>>(emptyList())
    val combos: StateFlow<List<Recipe>> = _combos.asStateFlow()

    fun refreshCombos() {
        viewModelScope.launch(safe + Dispatchers.IO) { _combos.value = app.recipes.list() }
    }

    /** Áp combo cho ảnh đang sửa thành một mục lịch sử; sau đó vẫn kéo thanh chỉnh tay được. */
    fun applyCombo(combo: Recipe) {
        val pid = _photoId.value
        change("dùng combo ${combo.name} cho ảnh $pid") { Combos.apply(it, pid, combo.layer) }
    }

    /** Lưu chỉnh đang thấy trên ảnh thành combo tên [name] (trùng tên thì ghi đè). */
    fun saveCombo(name: String, parts: Set<ComboPart>) {
        val pid = _photoId.value
        val flushed = persist(edits.flush())
        app.scope.launch(safe + Dispatchers.IO) {
            flushed?.join()
            val s = repo.observe(sessionId).value ?: return@launch
            try {
                app.recipes.save(Recipe(name, Combos.capture(s, pid, parts)))
                app.showMessage(app.getString(R.string.recipe_saved, name))
            } catch (e: Exception) {
                app.log("Lưu combo lỗi: ${e::class.java.simpleName}")
                app.showMessage(app.getString(R.string.action_failed))
            }
            refreshCombos()
        }
    }

    fun deleteCombo(name: String) {
        app.scope.launch(safe + Dispatchers.IO) {
            runCatching { app.recipes.delete(name) }.onFailure { app.log("Xóa combo lỗi: ${it::class.java.simpleName}") }
            refreshCombos()
        }
    }

    /** Gắn chỉnh đang thấy trên ảnh này vào các ảnh chụp tiếp theo (ảnh đã chụp không đổi). */
    fun useForNext() {
        val pid = _photoId.value
        val flushed = persist(edits.flush())
        app.log("UI: dùng chỉnh của ảnh $pid cho ảnh chụp tiếp")
        viewModelScope.launch(safe) {
            flushed?.join()
            repo.update(sessionId) { NextPhoto.like(it, pid) }
            _messages.tryEmit(app.getString(R.string.combo_next_set))
        }
    }

    fun nextOriginal() = change("ảnh chụp tiếp không chỉnh gì", NextPhoto::original)

    // --- Dáng người, cọ và xóa vật thể (Task 8 dựng màn hình, gọi các hàm này); chỉ ở bậc Ảnh (spec 5.3) ---

    /** Thêm một nét cọ đẩy thành một mục lịch sử (tối đa 64 nét/ảnh; quá thì bỏ qua). */
    fun addPush(stroke: PushStroke) {
        if (target != EditTarget.PHOTO) return
        val pid = _photoId.value
        val count = session.value?.photos?.get(pid)?.layer?.pushes?.size ?: 0
        BrushLogic.pushFullMessage(count)?.let {
            _messages.tryEmit(it)
            return
        }
        change("thêm nét đẩy ảnh $pid") { SessionOps.addPush(it, pid, stroke) }
    }

    /** Thêm các chấm khôi phục (một nét cọ khôi phục) thành một mục lịch sử (tối đa 256 chấm/ảnh). */
    fun addRestores(dots: List<RestoreDot>) {
        if (target != EditTarget.PHOTO || dots.isEmpty()) return
        val pid = _photoId.value
        val count = session.value?.photos?.get(pid)?.layer?.restores?.size ?: 0
        val (kept, message) = BrushLogic.restorePlan(count, dots)
        message?.let { _messages.tryEmit(it) }
        if (kept.isEmpty()) return
        change("thêm ${kept.size} chấm khôi phục ảnh $pid") { SessionOps.addRestores(it, pid, kept) }
    }

    /** Điểm bắt đầu kéo chân (y chuẩn hóa 0..1 theo chiều cao ảnh) ở bậc đang sửa; null = tự lấy từ hông. */
    fun setLegStart(y: Float?) = edit("điểm bắt đầu chân ${y ?: "tự động"}") { it.copy(legStart = y?.takeIf { v -> !v.isNaN() }?.coerceIn(0f, 1f)) }

    /** Bỏ một mảnh vá (xóa vật thể) của ảnh đang sửa, một mục lịch sử; hoàn tác đưa nó trở lại. */
    fun removePatch(id: String) {
        if (target != EditTarget.PHOTO) return
        val pid = _photoId.value
        change("bỏ mảnh vá $id ảnh $pid") { SessionOps.removePatch(it, pid, id) }
    }

    /**
     * Xóa vật thể: [mask] là vùng cần xóa trên lưới của ảnh xem trước. Chạy nền ([inpaintProgress] báo tiến độ),
     * xong thì thêm mảnh vá như một mục lịch sử. Không tìm được vùng nguồn → thông báo "Không tìm thấy vùng ảnh để
     * vá"; lỗi/hết bộ nhớ → thông báo lỗi (đã log). Một lần một việc; hủy bằng [cancelInpaint].
     */
    fun startInpaint(mask: InpaintMask) {
        if (target != EditTarget.PHOTO || inpaintJob?.isActive == true) return
        val pid = _photoId.value
        val photo = session.value?.photos?.get(pid) ?: return
        val original = File(app.store.sessionDir(sessionId), photo.file)
        val existing = photo.layer.patches
        app.log("UI: xóa vật thể ảnh $pid")
        inpaintJob = viewModelScope.launch(safe) {
            _inpaintProgress.value = 0f
            try {
                runFill(pid, original, existing, mask, null, _messages::tryEmit) { _inpaintProgress.value = it }
            } finally {
                _inpaintProgress.value = null
            }
        }
    }

    /**
     * Luồng chung của xóa vật thể trên máy ([filler] null = `objectFiller`: LaMa hoặc PatchMatch) và sửa vùng bằng Gemini: chạy [InpaintRunner],
     * thêm mảnh vá như MỘT mục lịch sử, báo [_patchAdded]. Trả mảnh đã thêm; thất bại/không có vùng nguồn → báo bằng
     * [report] và trả null. Mảnh luôn được `release` khi xong (dù hủy hay lỗi).
     */
    private suspend fun runFill(
        pid: String,
        original: File,
        existing: List<PatchRef>,
        mask: InpaintMask,
        filler: RegionFiller?,
        report: (String) -> Boolean,
        progress: (Float) -> Unit = {},
    ): PatchRef? {
        var savedId: String? = null
        try {
            when (val r = app.inpaint.runDetailed(sessionId, pid, original, existing, mask, progress, filler ?: app.objectFiller({ report(it) }, progress))) {
                is InpaintResult.Done -> {
                    savedId = r.ref.id
                    repo.update(sessionId) { s -> if (pid in s.photos) SessionOps.addPatch(s, pid, r.ref) else s }
                    _patchAdded.tryEmit(r.ref.id) // kết quả rõ ràng: UI bỏ vùng tô khi ảnh xem trước đã có mảnh này
                    return r.ref
                }
                InpaintResult.NoSource -> report(InpaintRunner.NO_SOURCE_MESSAGE)
                InpaintResult.EmptyMask -> Unit
                is InpaintResult.Failed -> report(r.message)
            }
            return null
        } finally {
            // Dù đã ghi vào lớp hay không (hủy, lỗi), mảnh không còn "đang vá": phần không được tham chiếu sẽ được dọn.
            savedId?.let { app.inpaint.release(it) }
        }
    }

    // ---- AI thành phẩm (Task 7): sửa vùng mặt nạ bằng Gemini qua cùng luồng mảnh vá ----

    /** "☁ Áp dụng" cho Xóa vật lớn / Trời xanh với mặt nạ tô tay ([mask] trên lưới ảnh xem trước). */
    fun aiFill(mode: GenerativeMode, mask: InpaintMask) = startFill(mode, mask, confirmedLimit = false)

    /** "☁ Là phẳng quần áo": mặt nạ lấy từ lớp quần áo của phân tích; không có quần áo → báo, không gọi cloud. */
    fun aiClothes() {
        if (target != EditTarget.PHOTO || _ai.value.running != null) return
        val pid = _photoId.value
        val photo = session.value?.photos?.get(pid) ?: return
        val original = File(app.store.sessionDir(sessionId), photo.file)
        val token = aiRuns.begin()
        _ai.update { it.copy(running = AiRun.FILL) }
        aiJob = viewModelScope.launch(safe) {
            try {
                val (mask, why) = clothesMask(pid, original)
                if (!aiRuns.isCurrent(token)) return@launch
                if (mask == null) {
                    _aiMessages.tryEmit(why)
                    return@launch
                }
                fillGated(token, pid, original, photo.layer.patches, GenerativeMode.CLOTHES, mask, confirmedLimit = false)
            } finally {
                if (aiRuns.isCurrent(token)) _ai.update { it.copy(running = null) }
                refreshGate()
            }
        }
    }

    /** Mặt nạ quần áo của ảnh, hoặc (null, lý do tiếng Việt) khi phân tích hỏng / không thấy quần áo. */
    private suspend fun clothesMask(pid: String, original: File): Pair<InpaintMask?, String> {
        val (analysis, cat) = app.analysis.get(sessionId, pid, original) ?: return null to "Không phân tích được ảnh này"
        val mask = withContext(Dispatchers.Default) {
            ClothesMask.from(SkinMask.build(cat, analysis.faces, analysis.imageW, analysis.imageH))
        }
        return mask to ClothesMask.NOT_FOUND_MESSAGE
    }

    private fun startFill(mode: GenerativeMode, mask: InpaintMask, confirmedLimit: Boolean) {
        if (target != EditTarget.PHOTO || _ai.value.running != null) return
        val pid = _photoId.value
        val photo = session.value?.photos?.get(pid) ?: return
        val original = File(app.store.sessionDir(sessionId), photo.file)
        val token = aiRuns.begin()
        _ai.update { it.copy(running = AiRun.FILL) }
        aiJob = viewModelScope.launch(safe) {
            try {
                fillGated(token, pid, original, photo.layer.patches, mode, mask, confirmedLimit)
            } finally {
                if (aiRuns.isCurrent(token)) _ai.update { it.copy(running = null) }
                refreshGate()
            }
        }
    }

    /** Qua [com.tetherlut.app.ai.CloudGate] (khóa/mạng → báo lý do; chạm giới hạn → hỏi trước) rồi gọi Gemini. */
    private suspend fun fillGated(
        token: Int,
        pid: String,
        original: File,
        existing: List<PatchRef>,
        mode: GenerativeMode,
        mask: InpaintMask,
        confirmedLimit: Boolean,
    ) {
        val gateNow = withContext(Dispatchers.IO) { app.cloudGate.check() }
        _gate.value = gateNow
        if (!aiRuns.isCurrent(token)) return
        gateReason(gateNow)?.let {
            _aiMessages.tryEmit(it)
            return
        }
        if (gateNow is GateResult.OverLimit && !confirmedLimit) {
            _ai.update { it.copy(limitAsk = LimitAsk(gateNow.used, gateNow.limit, all = false, clothes = false, fill = PendingFill(mode, mask))) }
            return
        }
        app.log("UI: AI thành phẩm ${mode.name} ảnh $pid")
        val ref = runFill(pid, original, existing, mask, app.geminiFiller(mode), _aiMessages::tryEmit)
        if (ref != null && aiRuns.isCurrent(token)) {
            _ai.update { it.copy(lastFill = LastFill(pid, ref.id)) }
        }
    }

    /** Bước "là phẳng quần áo" của "AI làm hết" (gắn vào [clothesStep]); lỗi trả về để hiện, không ném. */
    private suspend fun clothesStepRun(): Result<Unit> {
        val pid = _photoId.value
        val photo = session.value?.photos?.get(pid) ?: return Result.success(Unit)
        val original = File(app.store.sessionDir(sessionId), photo.file)
        val (mask, why) = clothesMask(pid, original)
        if (mask == null) return Result.failure(AiFailure(why))
        val gateNow = withContext(Dispatchers.IO) { app.cloudGate.check() }
        _gate.value = gateNow
        when (val d = CloudDecision.of(gateNow, confirmedLimit = false)) {
            CloudDecision.Proceed -> Unit
            is CloudDecision.Block -> return Result.failure(AiFailure(d.reason))
            is CloudDecision.Ask -> {
                // Lần gọi thứ hai của "AI làm hết" cũng phải hỏi khi chạm giới hạn; hủy lượt thì CancellationException thoát.
                val answer = CompletableDeferred<Boolean>()
                clothesAnswer = answer
                _ai.update { it.copy(limitAsk = LimitAsk(d.used, d.limit, all = true, clothes = true, step = true)) }
                val go = try {
                    answer.await()
                } finally {
                    clothesAnswer = null
                    _ai.update { if (it.limitAsk?.step == true) it.copy(limitAsk = null) else it }
                }
                if (!go) return Result.failure(AiFailure(CLOTHES_SKIPPED))
            }
        }
        var failure: String? = null
        // Mảnh vá hiện tại của ảnh (sau các bước trước), không phải ảnh chụp lúc bấm nút.
        val existing = session.value?.photos?.get(pid)?.layer?.patches.orEmpty()
        val ref = runFill(pid, original, existing, mask, app.geminiFiller(GenerativeMode.CLOTHES), { failure = it; true })
        if (ref != null) _ai.update { it.copy(lastFill = LastFill(pid, ref.id)) }
        return failure?.let { Result.failure(AiFailure(it)) } ?: Result.success(Unit)
    }

    /** "Bỏ": bỏ mảnh AI vừa thêm khỏi lớp ảnh (một mục lịch sử, hoàn tác được; tệp mảnh dọn khi đóng màn). */
    fun aiRemoveFill() {
        val last = _ai.value.lastFill ?: return
        if (last.photoId != _photoId.value || _ai.value.running != null) return
        _compareHide.value = null
        _ai.update { it.copy(lastFill = null) }
        removePatch(last.patchId)
    }

    /** Giữ "So sánh trước/sau": xem trước vẽ không có mảnh AI vừa thêm; nhả thì hiện lại. */
    fun aiCompare(on: Boolean) {
        val last = _ai.value.lastFill
        _compareHide.value = if (on && last != null && last.photoId == _photoId.value) last.patchId else null
    }

    // ---- Đổi nền / xóa nền (Task 8) ----

    /**
     * Đổi nền bằng [choice] (nền dựng sẵn; "Xóa nền" = Trắng; hoặc ảnh trong máy). [cloud] = ô "☁ Hòa ánh sáng nền" đã
     * tick (chỉ khi thợ bấm; cổng chặn thì vẫn áp nền trên máy kèm lý do; chạm giới hạn thì hỏi trước). Kết quả là một
     * mảnh vá toàn khung (một bước hoàn tác), có "So sánh" và "Bỏ" như AI thành phẩm.
     */
    fun setBgCloud(on: Boolean) = _ai.update { it.copy(bgCloud = on) }

    fun aiBackground(choice: BackgroundChoice, cloud: Boolean) = startBackground(choice, cloud, confirmedLimit = false)

    private fun startBackground(choice: BackgroundChoice, cloud: Boolean, confirmedLimit: Boolean) {
        if (target != EditTarget.PHOTO || _ai.value.running != null) return
        val pid = _photoId.value
        val photo = session.value?.photos?.get(pid) ?: return
        val original = File(app.store.sessionDir(sessionId), photo.file)
        val token = aiRuns.begin()
        _ai.update { it.backgroundStarted() }
        aiJob = viewModelScope.launch(safe) {
            try {
                // Chưa có phân tích → chạy trước (vòng quay "Đang nhận diện người…"); đã có thì trả ngay từ bộ nhớ đệm.
                app.analysis.get(sessionId, pid, original)
                if (!aiRuns.isCurrent(token)) return@launch
                _ai.update { it.copy(bgPhase = BgPhase.COMPOSE) }
                val existing = session.value?.photos?.get(pid)?.layer?.patches.orEmpty()
                app.log("UI: đổi nền ảnh $pid (${if (choice is BackgroundChoice.BuiltIn) choice.bg.id else "ảnh trong máy"}${if (cloud) ", hòa ánh sáng" else ""})")
                when (val r = app.background.run(BackgroundRequest(sessionId, pid, original, existing), choice, cloud, confirmedLimit)) {
                    is BackgroundResult.Done -> {
                        repo.update(sessionId) { s -> if (pid in s.photos) SessionOps.addPatch(s, pid, r.ref) else s }
                        _patchAdded.tryEmit(r.ref.id)
                        if (aiRuns.isCurrent(token)) _ai.update { it.copy(lastFill = LastFill(pid, r.ref.id)) }
                        r.notice?.let { _aiMessages.tryEmit(it) }
                    }
                    is BackgroundResult.Failed -> _aiMessages.tryEmit(r.message)
                    is BackgroundResult.AskLimit -> if (aiRuns.isCurrent(token)) {
                        _ai.update {
                            it.copy(limitAsk = LimitAsk(r.used, r.limit, all = false, clothes = false, background = PendingBackground(choice)))
                        }
                    }
                }
            } finally {
                // Mảnh đã ghi vào lớp (hoặc bị hủy giữa chừng) không còn "đang vá": phần không được tham chiếu sẽ được dọn.
                app.background.inFlight.forEach(app.background::release)
                if (aiRuns.isCurrent(token)) _ai.update { it.copy(running = null, bgPhase = null) }
                refreshGate()
            }
        }
    }

    /** Hủy lần xóa vật thể đang chạy (không để lại tệp). */
    fun cancelInpaint() {
        inpaintJob?.cancel()
    }

    fun go(delta: Int) {
        val s = session.value ?: return
        val next = runCatching { EditorLogic.neighbor(s, target, _photoId.value, delta) }.getOrNull() ?: return
        persist(edits.flush()) // ghi cho ảnh hiện tại trước khi chuyển
        edits.pressed()
        transient.value = null
        _face.value = null
        _person.value = null
        visited += next
        aiRuns.invalidate() // lượt cũ không được đụng trạng thái của ảnh mới
        aiJob?.cancel() // thẻ AI gắn với ảnh đã hỏi
        _compareHide.value = null
        _ai.value = AiUi()
        _photoId.value = next
        savedState["photoId"] = next
    }

    fun save() {
        val pid = _photoId.value
        if (pid in PhotoSaving.savingIds.value) return
        val write = persist(edits.flush())
        PhotoSaving.save(app, sessionId, pid) { write?.join() }
    }

    private val _toPost = MutableSharedFlow<String>(extraBufferCapacity = 1)

    /** Địa chỉ tệp đã lưu của ảnh vừa bấm Đăng. */
    val toPost: SharedFlow<String> = _toPost.asSharedFlow()

    /** Đăng ảnh đang sửa: bản đã lưu còn đúng chỉnh hiện tại thì dùng luôn, không thì lưu trước. */
    fun post() {
        val pid = _photoId.value
        val write = persist(edits.flush())
        app.log("UI: đăng ảnh $pid")
        viewModelScope.launch(safe) {
            write?.join()
            PhotoSaving.fresh(app, sessionId, pid)?.let { _toPost.emit(it) }
        }
    }

    /** Ảnh thu nhỏ của ảnh đang sửa qua LUT [entry] (null = "Gốc"); cache trong bộ nhớ. */
    suspend fun lutThumb(image: PreviewImage, entry: LutEntry?): Bitmap? {
        if (entry == null) return image.small
        val key = "${image.photoId}|${image.patchKey}|${entry.id}|${entry.contentHash}"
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
        val opened = visited.toSet()
        app.scope.launch(Dispatchers.IO + safe) { cleanupPatches(opened) }
    }

    /**
     * Xóa mảnh vá không còn được tham chiếu (ví dụ nhánh làm lại đã bị bỏ, hoặc lần vá bị hủy) của các ảnh [photoIds].
     * Giữ mọi mảnh của lớp hiện tại và của mọi lớp trong lịch sử đã lưu (hoàn tác và làm lại), cùng các mảnh đang vá.
     */
    private fun cleanupPatches(photoIds: Set<String>) {
        val s = repo.observe(sessionId).value ?: return
        val patches = app.patchStore(sessionId)
        for (pid in photoIds) {
            val photo = s.photos[pid] ?: continue
            patches.deleteUnreferenced(pid, PatchLayers.keepIds(photo, app.inpaint.inFlight + app.background.inFlight))
        }
    }

    /** Cache trên đĩa → DONE ngay; chưa có → RUNNING rồi phân tích (DONE hoặc FAILED). Không ném lỗi. */
    private suspend fun scan(pid: String, file: String, needBodies: Boolean, emit: suspend (FaceScan) -> Unit) {
        val cached = app.analysis.cached(sessionId, pid)
        val usable = cached != null && !cached.first.outdated(needBodies)
        if (usable) {
            emit(FaceScan(pid, AnalysisStatus.DONE, cached))
            return
        }
        if (cached != null && cached.first.faces.isNotEmpty()) {
            // Bản v1 cũ còn dùng được (mặt, da): hiện nó ngay, không nháy "đang phân tích" trong lúc lấy dáng người.
            emit(FaceScan(pid, AnalysisStatus.DONE, cached, bodiesPending = needBodies))
        } else {
            emit(FaceScan(pid, AnalysisStatus.RUNNING))
            // Vuốt qua nhiều ảnh chưa phân tích: chờ một chút để lần vuốt tiếp hủy trước khi bắt đầu phân tích (việc đã
            // bắt đầu chạy tiếp trong AnalysisRepository và xếp hàng trên luồng MediaPipe, làm chậm ảnh dừng lại).
            delay(SCAN_DELAY_MS)
        }
        val r = try {
            app.analysis.get(sessionId, pid, File(app.store.sessionDir(sessionId), file), needBodies)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            app.log("Phân tích ảnh $pid lỗi: $t")
            null
        }
        bodyPending.update { it - pid }
        when {
            r != null -> emit(FaceScan(pid, AnalysisStatus.DONE, r))
            cached != null -> emit(FaceScan(pid, AnalysisStatus.DONE, cached)) // lỗi: giữ v1, hết "đang nhận diện"
            else -> emit(FaceScan(pid, AnalysisStatus.FAILED, null))
        }
    }

    /** Kế hoạch làm đẹp cho xem trước; null khi không có làm đẹp hoặc chưa/không có phân tích. Lỗi → null (log). */
    private fun planFor(inp: BeautyInputs): BeautyPlan? {
        val (analysis, mask) = inp.result ?: return null
        // Thông số hiệu lực đầy đủ phần làm đẹp (giá trị, theo mặt, theo người, điểm chân, nét đẩy, khôi phục).
        val p = inp.params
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

    private suspend fun loadLut(id: String): CubeLut? = try {
        app.withLuts { it.get(id) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        app.log("Không nạp được LUT $id: $e")
        null
    }

    /**
     * Mảnh vá của ảnh [pid]. Mảnh vá đổi điểm ảnh nguồn nên luôn hiện (xem trước và dải LUT) ở mọi bậc sửa
     * (ảnh/cảnh/buổi); khuôn mặt, người, nét đẩy và khôi phục thì vẫn theo bậc. Công cụ vá chỉ chạy ở bậc Ảnh.
     */
    private fun patchesOf(s: Session, pid: String): List<PatchRef> =
        s.photos[pid]?.layer?.patches.orEmpty()

    private fun loadPreview(key: PreviewKey, file: File): PreviewImage? = try {
        _previewError.value = null
        val decoded = fitLongEdge(ImageLoader.decodeSampled(file, PREVIEW_EDGE, key.patches.isNotEmpty()), PREVIEW_EDGE)
        // Mảnh vá dán lên ảnh đã xoay ở độ phân giải xem trước, trước mọi lượt dựng; mảnh hỏng thì bỏ qua (log).
        val full = PatchApplier.apply(decoded, key.photoId, key.patches, app.patchStore(sessionId), app::log).bitmap
        val small = Bitmap.createScaledBitmap(full, scaledW(full, THUMB_EDGE), scaledH(full, THUMB_EDGE), true)
        if (small.hasAlpha()) small.setHasAlpha(false)
        PreviewImage(key.photoId, full, small, key.patches.joinToString(",") { it.id })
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
        const val CLOTHES_SKIPPED = "Đã bỏ qua bước là quần áo"

        /** Cạnh dài của hai ảnh dùng để lấy thống kê màu khi bắt chước màu. */
        const val COLOR_MATCH_EDGE = 512

        /** Chờ trước khi phân tích ảnh chưa có cache (vuốt nhanh qua ảnh thì không phân tích). */
        const val SCAN_DELAY_MS = 400L

        /**
         * Lần chạm thứ hai phải chạm xuống trong doubleTapTimeout và nhả trong longPressTimeout (điều kiện của
         * detector), nên reset luôn tới trước khi hết thời gian này.
         */
        val TAP_COMMIT_DELAY_MS =
            (android.view.ViewConfiguration.getDoubleTapTimeout() + android.view.ViewConfiguration.getLongPressTimeout()).toLong()

    }
}
