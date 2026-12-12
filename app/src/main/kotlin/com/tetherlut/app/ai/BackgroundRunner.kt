package com.tetherlut.app.ai

import com.tetherlut.app.beauty.DecodedImage
import com.tetherlut.app.beauty.RegionFiller
import com.tetherlut.app.beauty.Resample
import com.tetherlut.edit.PatchRef
import com.tetherlut.edit.ai.GeminiError
import com.tetherlut.edit.ai.GenerativeMode
import com.tetherlut.edit.background.BackgroundComposer
import com.tetherlut.edit.background.BuiltInBackground
import com.tetherlut.edit.beauty.PersonMask
import com.tetherlut.edit.inpaint.PatchComposite
import com.tetherlut.edit.inpaint.PatchStore
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Ảnh cần đổi nền: buổi, ảnh, tệp gốc và các mảnh vá đang có (để dựng ảnh gửi cloud giống ảnh thợ đang thấy). */
class BackgroundRequest(val sessionId: String, val photoId: String, val original: File, val existing: List<PatchRef>)

/** Mặt nạ người của ảnh cùng kích thước ảnh (để tính cỡ mảnh). */
class PersonSource(val imageW: Int, val imageH: Int, val mask: PersonMask)

/** Nguồn nền thợ chọn: nền dựng sẵn (kể cả "Xóa nền" = Trắng) hoặc ảnh trong máy. */
sealed interface BackgroundChoice {
    data class BuiltIn(val bg: BuiltInBackground) : BackgroundChoice
    data class Gallery(val uri: String) : BackgroundChoice
}

sealed interface BackgroundResult {
    /** [notice] khác null khi nền trên máy đã áp nhưng phần cloud không chạy (lý do bằng tiếng Việt). */
    data class Done(val ref: PatchRef, val notice: String? = null) : BackgroundResult
    data class Failed(val message: String) : BackgroundResult

    /** Chạm giới hạn tháng khi bật "☁ Hòa ánh sáng": chưa làm gì, hỏi "Vẫn gọi?" rồi chạy lại với `confirmedLimit`. */
    data class AskLimit(val used: Int, val limit: Int) : BackgroundResult
}

/** Lỗi của nguồn (vd. phân tích hỏng) kèm câu tiếng Việt để hiện nguyên văn. */
class BackgroundFailure(message: String) : Exception(message)

/**
 * Đổi nền / xóa nền: một mảnh toàn khung (`PatchRef(id, 0, 0, 1, 1)`) gồm nền sau người (alpha = 1 − mặt nạ người).
 * Chạy ở `Dispatchers.Default`; tối đa hai mảng cỡ mảnh sống cùng lúc (nền → mảnh, rồi bỏ nền). Hủy thì không để lại tệp.
 * Có "☁ Hòa ánh sáng": ghép mảnh lên ảnh, thu về ≤ cạnh dài của bộ điền, gửi Gemini (BACKGROUND) với mặt nạ = vùng nền
 * và lưu mảnh ở cỡ đó (alpha = vùng nền, người không đổi). Cổng cloud chặn hoặc Gemini lỗi → áp nền trên máy kèm lý do;
 * không bao giờ tự gọi lại.
 */
class BackgroundRunner(
    private val storeFor: (sessionId: String) -> PatchStore,
    /** null = ảnh không có người. Có thể ném [BackgroundFailure]. */
    private val person: suspend (BackgroundRequest) -> PersonSource?,
    /** Giải mã ảnh nền trong máy (cạnh không cần lớn hơn pw×ph); null = không đọc được. */
    private val gallery: (uri: String, pw: Int, ph: Int) -> DecodedImage?,
    /** ARGB của ảnh (đã dán mảnh vá hiện có) ở cỡ w×h. */
    private val photo: (BackgroundRequest, w: Int, h: Int) -> IntArray,
    private val fillerFor: (GenerativeMode) -> RegionFiller,
    private val gate: suspend () -> GateResult,
    private val log: (String) -> Unit,
    private val newId: () -> String = { UUID.randomUUID().toString().replace("-", "") },
) {
    private val running = ConcurrentHashMap.newKeySet<String>()

    /** Id các mảnh đã lưu nhưng chưa [release] (đưa vào tập giữ lại khi dọn). */
    val inFlight: Set<String> get() = running.toSet()

    fun release(id: String) {
        running.remove(id)
    }

    suspend fun run(
        req: BackgroundRequest,
        choice: BackgroundChoice,
        cloud: Boolean,
        confirmedLimit: Boolean = false,
    ): BackgroundResult = withContext(Dispatchers.Default) {
        var savedId: String? = null
        val store = storeFor(req.sessionId)
        try {
            val src = person(req)
            ensureActive()
            if (src == null) return@withContext BackgroundResult.Failed(NO_PERSON_MESSAGE)
            val (pw, ph) = BackgroundComposer.patchSize(src.imageW, src.imageH)

            var notice: String? = null
            var useCloud = false
            if (cloud) {
                when (val d = CloudDecision.of(gate(), confirmedLimit)) {
                    CloudDecision.Proceed -> useCloud = true
                    is CloudDecision.Ask -> return@withContext BackgroundResult.AskLimit(d.used, d.limit)
                    is CloudDecision.Block -> notice = "${d.reason}$LOCAL_SUFFIX"
                }
            }

            var background: IntArray? = when (choice) {
                is BackgroundChoice.BuiltIn -> BackgroundComposer.gradient(choice.bg, pw, ph)
                is BackgroundChoice.Gallery -> {
                    val img = gallery(choice.uri, pw, ph) ?: return@withContext BackgroundResult.Failed(GALLERY_UNREADABLE)
                    // galleryImage đã phủ/cắt đúng cỡ mảnh; chỉ phủ lại khi cỡ khác (ví dụ bộ giải mã thay thế).
                    if (img.width == pw && img.height == ph) img.pixels
                    else BackgroundComposer.coverFit(img.pixels, img.width, img.height, pw, ph)
                }
            }
            ensureActive()
            var patch: IntArray = BackgroundComposer.toPatch(background!!, pw, ph, src.mask)
                ?: return@withContext BackgroundResult.Failed(NO_PERSON_MESSAGE)
            background = null
            ensureActive()

            var w = pw
            var h = ph
            if (useCloud) {
                try {
                    val blended = blendWithGemini(req, patch, pw, ph)
                    if (blended != null) {
                        patch = blended.pixels
                        w = blended.width
                        h = blended.height
                    } else {
                        notice = "Gemini không trả ảnh$LOCAL_SUFFIX"
                    }
                } catch (e: GeminiError) {
                    log("Hòa ánh sáng nền ảnh ${req.photoId} lỗi: ${e.messageVi}")
                    notice = "${e.messageVi}$LOCAL_SUFFIX"
                }
            }
            ensureActive()

            val id = newId()
            running += id
            savedId = id
            store.save(req.photoId, id, patch, w, h)
            ensureActive()
            log("Đổi nền ảnh ${req.photoId}: mảnh $id ${w}x$h" + if (useCloud && notice == null) " (hòa ánh sáng bằng Gemini)" else "")
            savedId = null
            BackgroundResult.Done(PatchRef(id, 0f, 0f, 1f, 1f), notice)
        } catch (e: CancellationException) {
            discard(store, req.photoId, savedId)
            throw e
        } catch (e: BackgroundFailure) {
            discard(store, req.photoId, savedId)
            BackgroundResult.Failed(e.message ?: GENERIC_FAILURE)
        } catch (e: OutOfMemoryError) {
            discard(store, req.photoId, savedId)
            log("Đổi nền ảnh ${req.photoId}: hết bộ nhớ")
            BackgroundResult.Failed(OOM_MESSAGE)
        } catch (t: Throwable) {
            discard(store, req.photoId, savedId)
            log("Đổi nền ảnh ${req.photoId} lỗi: ${t::class.java.simpleName}")
            BackgroundResult.Failed(GENERIC_FAILURE)
        }
    }

    /**
     * Ghép [patch] (pw×ph) lên ảnh ở cỡ làm việc của bộ điền, gửi vùng nền cho Gemini, trả mảnh cỡ làm việc: màu = kết
     * quả Gemini, alpha = alpha của mảnh trên máy (vùng nền). null khi bộ điền không trả ảnh. Có thể ném [GeminiError].
     */
    private suspend fun blendWithGemini(req: BackgroundRequest, patch: IntArray, pw: Int, ph: Int): DecodedImage? {
        val filler = fillerFor(GenerativeMode.BACKGROUND)
        val scale = filler.maxWorkSide.toFloat() / max(pw, ph)
        val ws = if (scale < 1f) (pw * scale).roundToInt().coerceAtLeast(1) else pw
        val hs = if (scale < 1f) (ph * scale).roundToInt().coerceAtLeast(1) else ph
        val small = if (scale < 1f) Resample.downColors(patch, pw, ph, ws, hs) else patch
        val composite = photo(req, ws, hs)
        PatchComposite.apply(composite, ws, hs, small, ws, hs, PatchRef("bg", 0f, 0f, 1f, 1f))
        val mask = ByteArray(ws * hs) { if (small[it] ushr 24 != 0) -1 else 0 } // đúng 0/255, trắng = vùng nền
        val filled = filler.fill(composite, ws, hs, mask) ?: return null
        val out = IntArray(ws * hs) { (small[it] and 0xFF000000.toInt()) or (filled[it] and 0xFFFFFF) }
        return DecodedImage(out, ws, hs)
    }

    private fun discard(store: PatchStore, photoId: String, id: String?) {
        if (id == null) return
        running.remove(id)
        try {
            store.delete(photoId, id)
        } catch (t: Throwable) {
            log("Không xóa được mảnh dở $id: ${t::class.java.simpleName}")
        }
    }

    companion object {
        const val NO_PERSON_MESSAGE = "Không nhận ra người trong ảnh – không đổi nền được"
        const val GALLERY_UNREADABLE = "Không đọc được ảnh nền"
        const val OOM_MESSAGE = "Không đủ bộ nhớ để đổi nền"
        const val GENERIC_FAILURE = "Không đổi nền được – xem log"
        private const val LOCAL_SUFFIX = " – đã đổi nền trên máy"
    }
}
