package com.tetherlut.app.beauty

import com.tetherlut.edit.PatchRef
import com.tetherlut.edit.inpaint.IntRect
import com.tetherlut.edit.inpaint.PatchComposite
import com.tetherlut.edit.inpaint.StoredPatch
import com.tetherlut.edit.session.Photo
import kotlin.math.ceil
import kotlin.math.floor
import kotlinx.coroutines.CancellationException

/** Phần thuần (không Android) của việc dán mảnh vá vào ảnh và của việc xác định mảnh nào còn được dùng. */
object PatchLayers {
    private const val EPS = 1e-3f

    /** Khung điểm ảnh của [ref] trong ảnh [w]×[h] (kẹp trong ảnh); null khi rỗng hoặc nằm ngoài ảnh. */
    fun regionOf(ref: PatchRef, w: Int, h: Int): IntRect? {
        if (!(ref.w > 0f && ref.h > 0f) || w <= 0 || h <= 0) return null
        val r = IntRect(
            floor(ref.x * w + EPS).toInt().coerceIn(0, w),
            floor(ref.y * h + EPS).toInt().coerceIn(0, h),
            ceil((ref.x + ref.w) * w - EPS).toInt().coerceIn(0, w),
            ceil((ref.y + ref.h) * h - EPS).toInt().coerceIn(0, h),
        )
        return r.takeIf { it.width > 0 && it.height > 0 }
    }

    /**
     * Dán lần lượt các mảnh [patches] (đúng thứ tự danh sách) vào [pixels] (ARGB, kích thước [region]) là một vùng
     * của ảnh [imgW]×[imgH]. Mảnh không có/hỏng ([load] trả null hoặc ném lỗi) bị bỏ qua và ghi log, không bao giờ
     * làm hỏng cả lượt dựng.
     */
    fun applyToRegion(
        pixels: IntArray,
        region: IntRect,
        imgW: Int,
        imgH: Int,
        patches: List<PatchRef>,
        load: (PatchRef) -> StoredPatch?,
        log: (String) -> Unit = {},
    ): List<String> {
        val skipped = ArrayList<String>()
        val rw = region.width.toFloat()
        val rh = region.height.toFloat()
        for (ref in patches) {
            val frame = regionOf(ref, imgW, imgH) ?: continue
            if (frame.right <= region.left || frame.left >= region.right || frame.bottom <= region.top || frame.top >= region.bottom) continue
            try {
                val stored = load(ref)
                if (stored == null) {
                    log("Bỏ qua mảnh vá ${ref.id}: không đọc được")
                    skipped += ref.id
                    continue
                }
                // Khung của mảnh theo hệ tọa độ của vùng (chuẩn hóa theo kích thước vùng).
                val local = PatchRef(ref.id, (ref.x * imgW - region.left) / rw, (ref.y * imgH - region.top) / rh, ref.w * imgW / rw, ref.h * imgH / rh)
                PatchComposite.apply(pixels, region.width, region.height, stored.argb, stored.w, stored.h, local)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                log("Bỏ qua mảnh vá ${ref.id}: $t")
                skipped += ref.id
            }
        }
        return skipped
    }

    const val EXPORT_PATCH_FAILED = "Không áp được vùng xóa vật thể, ảnh chưa được lưu"

    /**
     * Chính sách xuất: ảnh lưu ra không được lặng lẽ thiếu vùng đã xóa vật thể (khóa render sẽ nói là có), nên nếu có
     * mảnh nào ([skipped]) không áp được thì Lưu thất bại bằng một `IllegalStateException` tiếng Việt (câu này được
     * `EditorLogic.saveErrorMessage` hiện nguyên văn). Xem trước và ảnh thu nhỏ chỉ bỏ qua + log.
     */
    fun requireAllApplied(skipped: List<String>) {
        check(skipped.isEmpty()) { EXPORT_PATCH_FAILED }
    }

    /**
     * Mọi id mảnh vá còn được dùng của [photo]: lớp hiện tại và mọi lớp trong lịch sử đã lưu (cả phần hoàn tác lẫn
     * làm lại), cộng các id đang được vá ([inFlight]). `PatchStore.deleteUnreferenced` chỉ được gọi với tập này.
     */
    fun keepIds(photo: Photo, inFlight: Set<String> = emptySet()): Set<String> =
        (listOf(photo.layer) + photo.history.states).flatMap { l -> l.patches.map { it.id } }.toSet() + inFlight
}
