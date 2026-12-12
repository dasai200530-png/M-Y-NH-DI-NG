package com.tetherlut.app.beauty

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.tetherlut.app.ai.BackgroundRequest
import com.tetherlut.app.media.ImageLoader
import com.tetherlut.edit.inpaint.PatchStore
import kotlin.math.ceil

/** Phần Android của "đổi nền": giải mã ảnh nền trong máy và ảnh đang sửa ở cỡ làm việc (không dùng trong kiểm thử JVM). */
object BackgroundSources {
    /**
     * Ảnh nền từ Photo Picker, trả về ĐÚNG cỡ mảnh [pw]×[ph] (đã phủ kín, cắt giữa, không méo). Đọc kích thước trước,
     * chọn `inSampleSize` (lũy thừa 2) để cạnh dài sau giải mã ≥ cỡ cần và không quá 2× cỡ đó; giải mã từ luồng (không
     * đọc cả tệp vào bộ nhớ); xoay EXIF và phủ/cắt ở mức Bitmap, chỉ lấy điểm ảnh một lần ở cỡ mảnh. Mỗi bitmap trung
     * gian được thu hồi ngay. Không đọc được → null; hết bộ nhớ → ném [OutOfMemoryError] (bộ chạy báo "Không đủ bộ nhớ").
     */
    fun galleryImage(resolver: ContentResolver, uri: String, pw: Int, ph: Int): DecodedImage? {
        val u = Uri.parse(uri)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // inJustDecodeBounds: decodeStream luôn trả null theo hợp đồng, chỉ điền outWidth/outHeight.
        (resolver.openInputStream(u) ?: return null).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val orientation = try {
            resolver.openInputStream(u)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (e: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val swap = orientation in SWAPPING
        val ew = if (swap) bounds.outHeight else bounds.outWidth
        val eh = if (swap) bounds.outWidth else bounds.outHeight
        val sample = sampleFor(maxOf(pw.toFloat() / ew, ph.toFloat() / eh))
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
        }
        var bmp: Bitmap = resolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        try {
            bmp = ImageLoader.applyOrientation(bmp, orientation, strict = true)
            val sc = maxOf(pw.toFloat() / bmp.width, ph.toFloat() / bmp.height)
            val tw = maxOf(pw, ceil(bmp.width * sc).toInt())
            val th = maxOf(ph, ceil(bmp.height * sc).toInt())
            if (tw != bmp.width || th != bmp.height) {
                val scaled = Bitmap.createScaledBitmap(bmp, tw, th, true)
                if (scaled !== bmp) bmp.recycle()
                bmp = scaled
            }
            if (bmp.width != pw || bmp.height != ph) {
                val crop = Bitmap.createBitmap(bmp, (bmp.width - pw) / 2, (bmp.height - ph) / 2, pw, ph)
                if (crop !== bmp) bmp.recycle()
                bmp = crop
            }
            val px = IntArray(pw * ph)
            bmp.getPixels(px, 0, pw, 0, 0, pw, ph)
            return DecodedImage(px, pw, ph)
        } finally {
            bmp.recycle()
        }
    }

    private val SWAPPING = setOf(
        ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_ROTATE_270,
        ExifInterface.ORIENTATION_TRANSPOSE, ExifInterface.ORIENTATION_TRANSVERSE,
    )

    /** Lũy thừa 2 lớn nhất sao cho ảnh sau lấy mẫu vẫn phủ kín mảnh (`sample ≤ 1/cover`); tối thiểu 1. */
    internal fun sampleFor(cover: Float): Int {
        var sample = 1
        while (cover * sample * 2 <= 1f) sample *= 2
        return sample
    }

    /** Ảnh đang sửa (đã xoay, đã dán mảnh vá hiện có) thu về [w]×[h], ARGB. */
    fun photoPixels(req: BackgroundRequest, w: Int, h: Int, store: PatchStore, log: (String) -> Unit): IntArray {
        var bmp = ImageLoader.decodeSampled(req.original, maxOf(w, h), mutable = true)
        if (bmp.width != w || bmp.height != h) {
            val scaled = Bitmap.createScaledBitmap(bmp, w, h, true)
            if (scaled !== bmp) bmp.recycle()
            bmp = scaled
        }
        bmp = PatchApplier.apply(bmp, req.photoId, req.existing, store, log).bitmap
        try {
            val px = IntArray(w * h)
            bmp.getPixels(px, 0, w, 0, 0, w, h)
            return px
        } finally {
            bmp.recycle()
        }
    }
}
