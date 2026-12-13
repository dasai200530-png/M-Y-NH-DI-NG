package com.tetherlut.app.video

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import com.tetherlut.edit.video.Placement
import com.tetherlut.edit.video.PxRect
import com.tetherlut.edit.video.VideoSpec

/** Ghép một ảnh đã dựng lên khung PREP_W×PREP_H (nền mờ tối khi FIT_BLUR). */
object ItemComposer {
    private const val BLUR_DIV = 32
    private const val SCRIM = 0x59000000

    fun compose(src: Bitmap, placement: Placement): Bitmap {
        val out = Bitmap.createBitmap(VideoSpec.PREP_W, VideoSpec.PREP_H, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(out)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)
            placement.backdrop?.let { b ->
                // Làm mờ rẻ: thu nhỏ 1/32 có lọc rồi phóng lại có lọc.
                val small = Bitmap.createScaledBitmap(src, (b.w / BLUR_DIV).coerceAtLeast(1), (b.h / BLUR_DIV).coerceAtLeast(1), true)
                try {
                    canvas.drawBitmap(small, null, rect(b), paint)
                } finally {
                    if (small !== src) small.recycle()
                }
                canvas.drawColor(SCRIM)
            }
            canvas.drawBitmap(src, null, rect(placement.foreground), paint)
            return out
        } catch (t: Throwable) {
            out.recycle()
            throw t
        }
    }

    private fun rect(r: PxRect) = Rect(r.x, r.y, r.x + r.w, r.y + r.h)
}
