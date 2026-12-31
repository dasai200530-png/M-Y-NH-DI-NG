package com.tetherlut.app.beauty

import android.graphics.Bitmap
import com.tetherlut.app.media.ImageLoader
import com.tetherlut.edit.PatchRef
import com.tetherlut.edit.inpaint.IntRect
import com.tetherlut.edit.inpaint.PatchStore
import java.io.File
import kotlinx.coroutines.CancellationException

/** Mở ảnh gốc đủ phân giải (đã xoay) cho [InpaintRunner]; lỗi bộ nhớ thành `IllegalStateException` tiếng Việt. */
object BitmapInpaintOpener : InpaintSourceOpener {
    override fun open(original: File): InpaintSource {
        val (bmp, _) = ImageLoader.decodeForExport(original, Long.MAX_VALUE)
        return object : InpaintSource {
            override val width: Int get() = bmp.width
            override val height: Int get() = bmp.height

            override fun read(rect: IntRect): IntArray {
                val out = IntArray(rect.width * rect.height)
                bmp.getPixels(out, 0, rect.width, rect.left, rect.top, rect.width, rect.height)
                return out
            }

            override fun close() = bmp.recycle()
        }
    }
}

/**
 * Dán mảnh vá lên bitmap nguồn đã xoay **trước** mọi lượt dựng (xem trước, ảnh thu nhỏ, xuất), ở độ phân giải của
 * bitmap, theo thứ tự danh sách. Mỗi mảnh chỉ đọc/ghi khung của nó (không nhân đôi cả ảnh).
 */
object PatchApplier {
    /**
     * Trả bitmap đã dán (có thể chính [bmp] nếu nó ghi được, hoặc một bản sao mới, khi đó [bmp] bị thu hồi).
     * Mảnh thiếu/hỏng bị bỏ qua và ghi log; hết bộ nhớ khi sao chép → trả [bmp] chưa dán (log).
     */
    fun apply(bmp: Bitmap, photoId: String, patches: List<PatchRef>, store: PatchStore, log: (String) -> Unit): Applied {
        if (patches.isEmpty()) return Applied(bmp, emptyList())
        var dst = bmp
        if (!dst.isMutable) {
            // Dự phòng: người gọi nên giải mã sẵn ở dạng ghi được (ImageLoader mutable = true) khi có mảnh vá.
            dst = try {
                bmp.copy(Bitmap.Config.ARGB_8888, true)
            } catch (e: OutOfMemoryError) {
                log("Không đủ bộ nhớ để dán mảnh vá ảnh $photoId: $e")
                null
            } ?: return Applied(bmp, patches.map { it.id })
            bmp.recycle()
            dst.setHasAlpha(false)
        }
        val w = dst.width
        val h = dst.height
        val skipped = ArrayList<String>()
        for (ref in patches) {
            try {
                val region = PatchLayers.regionOf(ref, w, h) ?: continue
                val px = IntArray(region.width * region.height)
                dst.getPixels(px, 0, region.width, region.left, region.top, region.width, region.height)
                val bad = PatchLayers.applyToRegion(px, region, w, h, listOf(ref), { store.load(photoId, it.id) }, log)
                if (bad.isNotEmpty()) skipped += bad else dst.setPixels(px, 0, region.width, region.left, region.top, region.width, region.height)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                log("Bỏ qua mảnh vá ${ref.id} ảnh $photoId: $t")
                skipped += ref.id
            }
        }
        return Applied(dst, skipped)
    }

    /** Bitmap đã dán và id các mảnh không áp được (rỗng = đủ). */
    class Applied(val bitmap: Bitmap, val skipped: List<String>)
}
