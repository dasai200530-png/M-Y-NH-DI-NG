package com.tetherlut.app.beauty

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.net.Uri
import com.tetherlut.app.ai.BackgroundRequest
import com.tetherlut.app.media.ImageLoader
import com.tetherlut.edit.inpaint.PatchStore

/** Phần Android của "đổi nền": giải mã ảnh nền trong máy và ảnh đang sửa ở cỡ làm việc (không dùng trong kiểm thử JVM). */
object BackgroundSources {
    /**
     * Ảnh nền từ Photo Picker: lấy mẫu sao cho không nhỏ hơn mảnh [pw]×[ph] (không biết trước chiều xoay nên so cạnh
     * dài với cạnh dài, cạnh ngắn với cạnh ngắn), xoay theo EXIF. Không đọc được → null.
     */
    fun galleryImage(resolver: ContentResolver, uri: String, pw: Int, ph: Int): DecodedImage? {
        val bytes = resolver.openInputStream(Uri.parse(uri))?.use { it.readBytes() } ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val longNeed = maxOf(pw, ph)
        val shortNeed = minOf(pw, ph)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= longNeed && minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= shortNeed) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
        }
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val bmp = ImageLoader.applyOrientation(raw, bytes)
        try {
            val px = IntArray(bmp.width * bmp.height)
            bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
            return DecodedImage(px, bmp.width, bmp.height)
        } finally {
            bmp.recycle()
        }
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
