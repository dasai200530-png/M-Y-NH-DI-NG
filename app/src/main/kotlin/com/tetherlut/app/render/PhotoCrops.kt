package com.tetherlut.app.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import com.tetherlut.edit.crop.CropMath
import com.tetherlut.edit.crop.PhotoCrop

/**
 * Cắt và xoay thẳng ảnh đã dựng (sau màu và làm đẹp). Cùng phép biến đổi với [CropMath.sourcePoint]: ảnh xoay quanh
 * tâm, phóng vừa kín khung, rồi lấy khung cắt.
 */
object PhotoCrops {
    /** Ảnh đã cắt; [crop] null hoặc không cắt thì trả lại chính [src]. Có ảnh mới thì thu hồi [src]. */
    fun apply(src: Bitmap, crop: PhotoCrop?): Bitmap {
        if (crop == null || crop.isIdentity) return src
        val w = src.width
        val h = src.height
        val (px, py, pw, ph) = CropMath.pixelRect(crop, w, h).toList()
        val out = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
        val k = CropMath.fillScale(crop.angle, w, h)
        val m = Matrix().apply {
            postScale(k, k, w / 2f, h / 2f)
            postRotate(crop.angle, w / 2f, h / 2f)
            postTranslate(-px.toFloat(), -py.toFloat())
        }
        Canvas(out).apply {
            drawColor(Color.BLACK)
            drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        }
        src.recycle()
        return out
    }
}
