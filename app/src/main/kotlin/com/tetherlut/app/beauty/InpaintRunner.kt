package com.tetherlut.app.beauty

import com.tetherlut.edit.PatchRef
import com.tetherlut.edit.inpaint.InpaintRegion
import com.tetherlut.edit.inpaint.IntRect
import com.tetherlut.edit.inpaint.PatchMatch
import com.tetherlut.edit.inpaint.PatchStore
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** Mặt nạ vùng cần xóa trên lưới của ảnh xem trước ([w]×[h], byte khác 0 = xóa). */
class InpaintMask(val w: Int, val h: Int, val data: ByteArray) {
    init {
        require(w > 0 && h > 0 && data.size.toLong() == w.toLong() * h) { "mask size mismatch" }
    }
}

/** Ảnh gốc đã xoay ở đủ phân giải; chỉ cần đọc từng khung (bản Android giữ một Bitmap, bản thử giả lập). */
interface InpaintSource : AutoCloseable {
    val width: Int
    val height: Int

    /** ARGB của khung [rect] (nằm trong ảnh). */
    fun read(rect: IntRect): IntArray
}

fun interface InpaintSourceOpener {
    /** Đọc [original] ở đủ phân giải, đã xoay theo EXIF. Có thể ném (hết bộ nhớ, tệp hỏng). */
    fun open(original: File): InpaintSource
}

/** Kết quả một lần xóa vật thể; giao diện hiện thông báo của [NoSource]/[Failed], [EmptyMask] thì bỏ qua. */
sealed interface InpaintResult {
    data class Done(val ref: PatchRef) : InpaintResult

    /** Không có vùng ảnh nào để lấy mảnh (mặt nạ che gần hết vùng làm việc): "Không tìm thấy vùng ảnh để vá". */
    data object NoSource : InpaintResult

    /** Mặt nạ không có điểm nào. */
    data object EmptyMask : InpaintResult

    /** Lỗi (đã ghi log); [message] là câu tiếng Việt cho người dùng. */
    data class Failed(val message: String) : InpaintResult
}

/**
 * Xóa vật thể bằng PatchMatch (kế hoạch 4, mục 8): đọc ảnh đủ phân giải, dán các mảnh trước đó lên khung làm việc,
 * thu về ≤ 2048 nếu cần, vá, phóng lại, lưu mảnh ở độ phân giải của vùng làm việc. Chạy ở `Dispatchers.Default`,
 * hủy được (hủy thì không để lại tệp), lỗi (kể cả `OutOfMemoryError`) chỉ ghi log và trả kết quả thất bại.
 * Mỗi mảnh mới ghi xong nằm trong [inFlight] tới khi người gọi gọi [release] (sau khi đã ghi nó vào lớp của ảnh),
 * để dọn mảnh không dùng nửa chừng không xóa nhầm nó.
 */
class InpaintRunner(
    private val storeFor: (sessionId: String) -> PatchStore,
    private val opener: InpaintSourceOpener,
    private val log: (String) -> Unit,
    private val newId: () -> String = { UUID.randomUUID().toString().replace("-", "") },
) {
    private val running = ConcurrentHashMap.newKeySet<String>()

    /** Id các mảnh đã lưu nhưng chưa được [release] (đưa vào tập giữ lại khi dọn). */
    val inFlight: Set<String> get() = running.toSet()

    fun release(id: String) {
        running.remove(id)
    }

    /**
     * Như [runDetailed] nhưng chỉ trả [PatchRef] (null khi không vá được **hoặc bị hủy**). Khi bị hủy công việc gọi
     * vẫn ở trạng thái hủy nên người gọi không dùng giá trị trả về.
     */
    suspend fun run(
        sessionId: String,
        photoId: String,
        original: File,
        existing: List<PatchRef>,
        mask: InpaintMask,
        progress: (Float) -> Unit = {},
    ): PatchRef? = try {
        (runDetailed(sessionId, photoId, original, existing, mask, progress) as? InpaintResult.Done)?.ref
    } catch (e: CancellationException) {
        null
    }

    /** Ném [CancellationException] khi bị hủy (sau khi đã dọn tệp dở). Các kết quả khác xem [InpaintResult]. */
    suspend fun runDetailed(
        sessionId: String,
        photoId: String,
        original: File,
        existing: List<PatchRef>,
        mask: InpaintMask,
        progress: (Float) -> Unit = {},
    ): InpaintResult = withContext(Dispatchers.Default) {
        var savedId: String? = null
        val store = storeFor(sessionId)
        try {
            // Chỉ đọc khung làm việc rồi đóng nguồn ngay (nhả bitmap đủ phân giải trước khi vá).
            val w: Int
            val h: Int
            val rect: IntRect
            val fullMask: ByteArray
            var pixels: IntArray?
            opener.open(original).use { src ->
                w = src.width
                h = src.height
                val bounds = maskBounds(mask) ?: return@withContext InpaintResult.EmptyMask
                // Khung bao mặt nạ ở điểm ảnh đủ phân giải.
                val fx = w.toFloat() / mask.w
                val fy = h.toFloat() / mask.h
                val fullBounds = IntRect(
                    floor(bounds.left * fx).toInt().coerceIn(0, w),
                    floor(bounds.top * fy).toInt().coerceIn(0, h),
                    ceil(bounds.right * fx).toInt().coerceIn(0, w),
                    ceil(bounds.bottom * fy).toInt().coerceIn(0, h),
                )
                rect = InpaintRegion.workRect(fullBounds, w, h)
                val rw0 = rect.width
                fullMask = ByteArray(rw0 * rect.height)
                for (y in 0 until rect.height) {
                    val my = (((rect.top + y + 0.5f) * mask.h) / h).toInt().coerceIn(0, mask.h - 1)
                    for (x in 0 until rw0) {
                        val mx = (((rect.left + x + 0.5f) * mask.w) / w).toInt().coerceIn(0, mask.w - 1)
                        if (mask.data[my * mask.w + mx].toInt() != 0) fullMask[y * rw0 + x] = -1
                    }
                    if (y % 64 == 0) ensureActive()
                }
                pixels = src.read(rect)
            }
            val rw = rect.width
            val rh = rect.height
            ensureActive()
            PatchLayers.applyToRegion(pixels!!, rect, w, h, existing, { store.load(photoId, it.id) }, log)

            val scale = InpaintRegion.workScale(rect)
            val sw = if (scale < 1f) (rw * scale).roundToInt().coerceAtLeast(1) else rw
            val sh = if (scale < 1f) (rh * scale).roundToInt().coerceAtLeast(1) else rh
            var workPixels: IntArray? = if (scale < 1f) Resample.downColors(pixels!!, rw, rh, sw, sh) else pixels
            pixels = null
            val workMask = if (scale < 1f) Resample.downMask(fullMask, rw, rh, sw, sh) else fullMask
            ensureActive()

            var inpainted: IntArray? = PatchMatch.inpaint(workPixels!!, sw, sh, workMask, isCancelled = { !isActive }, progress = progress)
                ?: return@withContext InpaintResult.NoSource
            workPixels = null
            ensureActive()
            val full = if (scale < 1f) Resample.upColors(inpainted!!, sw, sh, rw, rh) else inpainted!!
            inpainted = null
            val patch = InpaintRegion.toPatch(full, fullMask, rw, rh)
            ensureActive()

            val id = newId()
            val ref = PatchRef(id, rect.left.toFloat() / w, rect.top.toFloat() / h, rw.toFloat() / w, rh.toFloat() / h)
            running += id
            savedId = id
            store.save(photoId, id, patch, rw, rh)
            ensureActive()
            log("Xóa vật thể ảnh $photoId: vùng ${rw}x$rh tại (${rect.left},${rect.top}), mảnh $id" + if (scale < 1f) ", vá ở ${sw}x$sh" else "")
            savedId = null
            InpaintResult.Done(ref)
        } catch (e: CancellationException) {
            discard(store, photoId, savedId)
            throw e
        } catch (e: OutOfMemoryError) {
            discard(store, photoId, savedId)
            log("Xóa vật thể ảnh $photoId: hết bộ nhớ (OutOfMemoryError): ${e.message}")
            InpaintResult.Failed("Không đủ bộ nhớ để xóa vùng này – thử vùng nhỏ hơn")
        } catch (t: Throwable) {
            discard(store, photoId, savedId)
            log("Xóa vật thể ảnh $photoId lỗi: $t")
            InpaintResult.Failed("Không xóa được vật thể – xem log")
        }
    }

    private fun discard(store: PatchStore, photoId: String, id: String?) {
        if (id == null) return
        running.remove(id)
        try {
            store.delete(photoId, id)
        } catch (t: Throwable) {
            log("Không xóa được mảnh dở $id: $t")
        }
    }

    private fun maskBounds(m: InpaintMask): IntRect? {
        var l = m.w
        var t = m.h
        var r = -1
        var b = -1
        for (y in 0 until m.h) for (x in 0 until m.w) {
            if (m.data[y * m.w + x].toInt() != 0) {
                if (x < l) l = x
                if (x > r) r = x
                if (y < t) t = y
                if (y > b) b = y
            }
        }
        return if (r < 0) null else IntRect(l, t, r + 1, b + 1)
    }

    companion object {
        const val NO_SOURCE_MESSAGE = "Không tìm thấy vùng ảnh để vá"
    }
}

/** Thu/phóng thuần cho vùng làm việc của [InpaintRunner]. */
internal object Resample {
    /** Thu bằng trung bình theo ô (mỗi điểm đích là trung bình các điểm nguồn nó phủ). */
    fun downColors(src: IntArray, w: Int, h: Int, dw: Int, dh: Int): IntArray {
        val out = IntArray(dw * dh)
        for (y in 0 until dh) {
            val y0 = y * h / dh
            val y1 = maxOf(y0 + 1, ((y + 1) * h + dh - 1) / dh).coerceAtMost(h)
            for (x in 0 until dw) {
                val x0 = x * w / dw
                val x1 = maxOf(x0 + 1, ((x + 1) * w + dw - 1) / dw).coerceAtMost(w)
                var a = 0L
                var r = 0L
                var g = 0L
                var b = 0L
                for (yy in y0 until y1) for (xx in x0 until x1) {
                    val p = src[yy * w + xx]
                    a += p ushr 24
                    r += p shr 16 and 255
                    g += p shr 8 and 255
                    b += p and 255
                }
                val n = (y1 - y0).toLong() * (x1 - x0)
                out[y * dw + x] = (((a + n / 2) / n).toInt() shl 24) or (((r + n / 2) / n).toInt() shl 16) or
                    (((g + n / 2) / n).toInt() shl 8) or ((b + n / 2) / n).toInt()
            }
        }
        return out
    }

    /** Thu mặt nạ 0/255 theo trung bình ô rồi lấy ngưỡng lại: ≥ 128 → 255, còn lại 0. */
    fun downMask(src: ByteArray, w: Int, h: Int, dw: Int, dh: Int): ByteArray {
        val out = ByteArray(dw * dh)
        for (y in 0 until dh) {
            val y0 = y * h / dh
            val y1 = maxOf(y0 + 1, ((y + 1) * h + dh - 1) / dh).coerceAtMost(h)
            for (x in 0 until dw) {
                val x0 = x * w / dw
                val x1 = maxOf(x0 + 1, ((x + 1) * w + dw - 1) / dw).coerceAtMost(w)
                var sum = 0L
                for (yy in y0 until y1) for (xx in x0 until x1) sum += if (src[yy * w + xx].toInt() != 0) 255 else 0
                val n = (y1 - y0).toLong() * (x1 - x0)
                out[y * dw + x] = if (sum / n >= 128) -1 else 0
            }
        }
        return out
    }

    /** Phóng song tuyến (tâm điểm ảnh), giữ alpha đầy. */
    fun upColors(src: IntArray, w: Int, h: Int, dw: Int, dh: Int): IntArray {
        val out = IntArray(dw * dh)
        val sx = w.toFloat() / dw
        val sy = h.toFloat() / dh
        for (y in 0 until dh) {
            val fy = ((y + 0.5f) * sy - 0.5f).coerceIn(0f, (h - 1).toFloat())
            val y0 = fy.toInt()
            val y1 = minOf(y0 + 1, h - 1)
            val ty = fy - y0
            for (x in 0 until dw) {
                val fx = ((x + 0.5f) * sx - 0.5f).coerceIn(0f, (w - 1).toFloat())
                val x0 = fx.toInt()
                val x1 = minOf(x0 + 1, w - 1)
                val tx = fx - x0
                fun ch(shift: Int): Int {
                    val a = (src[y0 * w + x0] shr shift and 255) * (1 - tx) + (src[y0 * w + x1] shr shift and 255) * tx
                    val b = (src[y1 * w + x0] shr shift and 255) * (1 - tx) + (src[y1 * w + x1] shr shift and 255) * tx
                    return (a * (1 - ty) + b * ty + 0.5f).toInt().coerceIn(0, 255)
                }
                out[y * dw + x] = (255 shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
            }
        }
        return out
    }
}
