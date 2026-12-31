package com.tetherlut.app.media

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.File

object ImageLoader {
    /** Decodes with a power-of-two sample so the long edge is >= [maxLongEdge] only when needed; result is oriented ARGB_8888. */
    fun decodeSampled(file: File, maxLongEdge: Int, mutable: Boolean = false): Bitmap {
        val (w, h) = bounds(file)
        var sample = 1
        while (maxOf(w, h) / (sample * 2) >= maxLongEdge) sample *= 2
        return decode(file, sample, false, mutable)
    }

    /** Ảnh gốc đã xoay, thu về cạnh dài [edge] (ít nhất 1 px mỗi cạnh) dạng mảng ARGB. */
    fun decodeArgb(file: File, edge: Int): IntArray = toArgb(decodeSampled(file, edge), edge)

    /** Ảnh từ Uri (Photo Picker), lấy mẫu rồi thu về cạnh dài [edge], mảng ARGB; không đọc được → ném lỗi. */
    fun decodeArgb(resolver: ContentResolver, uri: Uri, edge: Int): IntArray {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IllegalArgumentException("Không đọc được ảnh mẫu")
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= edge) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
        }
        val bmp = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: throw IllegalArgumentException("Không đọc được ảnh mẫu")
        return toArgb(bmp, edge)
    }

    private fun toArgb(bmp: Bitmap, edge: Int): IntArray {
        val scale = minOf(1f, edge.toFloat() / maxOf(bmp.width, bmp.height))
        val w = (bmp.width * scale).toInt().coerceAtLeast(1)
        val h = (bmp.height * scale).toInt().coerceAtLeast(1)
        val fit = if (w == bmp.width && h == bmp.height) bmp else Bitmap.createScaledBitmap(bmp, w, h, true)
        val px = IntArray(w * h)
        fit.getPixels(px, 0, w, 0, 0, w, h)
        if (fit !== bmp) fit.recycle()
        bmp.recycle()
        return px
    }

    /** Decodes with the sample size from [com.tetherlut.edit.render.ExportSizing]; returns the bitmap and the sample size used. */
    fun decodeForExport(file: File, maxPixels: Long, mutable: Boolean = false): Pair<Bitmap, Int> {
        val (w, h) = bounds(file)
        val sample = com.tetherlut.edit.render.ExportSizing.sampleSize(w, h, maxPixels)
        return decode(file, sample, true, mutable) to sample
    }

    /** Cỡ ảnh gốc sau khi xoay theo EXIF (chỉ đọc đầu tệp, không giải mã); null nếu không đọc được. */
    fun orientedSize(file: File): Pair<Int, Int>? {
        val (w, h) = try {
            bounds(file)
        } catch (e: IllegalArgumentException) {
            return null
        }
        val orientation = try {
            ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (e: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val swap = orientation == ExifInterface.ORIENTATION_ROTATE_90 || orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
            orientation == ExifInterface.ORIENTATION_TRANSPOSE || orientation == ExifInterface.ORIENTATION_TRANSVERSE
        return if (swap) h to w else w to h
    }

    private fun bounds(file: File): Pair<Int, Int> {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) throw IllegalArgumentException("Không đọc được ảnh: ${file.name}")
        return o.outWidth to o.outHeight
    }

    private fun decode(file: File, sample: Int, strict: Boolean, mutable: Boolean = false): Bitmap {
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inMutable = mutable
            inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
        }
        val bmp = BitmapFactory.decodeFile(file.path, opts)
            ?: throw IllegalArgumentException("Không đọc được ảnh: ${file.name}")
        // The renderer uploads raw bytes and expects opaque pixels.
        if (bmp.hasAlpha()) bmp.setHasAlpha(false)
        val orientation = try {
            ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (e: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        return applyOrientation(bmp, orientation, strict)
    }

    fun applyOrientation(bmp: Bitmap, bytes: ByteArray): Bitmap {
        val orientation = try {
            ExifInterface(ByteArrayInputStream(bytes))
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (e: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        return applyOrientation(bmp, orientation)
    }

    /** Returns [bmp] itself when no change is needed; otherwise a new bitmap and [bmp] is recycled. */
    fun applyOrientation(bmp: Bitmap, orientation: Int, strict: Boolean = false): Bitmap {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
            else -> return bmp
        }
        return try {
            val out = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            if (out !== bmp) bmp.recycle()
            out
        } catch (e: OutOfMemoryError) {
            if (strict) {
                bmp.recycle()
                throw IllegalStateException("Không đủ bộ nhớ để xoay ảnh – thử lại sau khi đóng bớt ứng dụng", e)
            }
            bmp
        }
    }
}
