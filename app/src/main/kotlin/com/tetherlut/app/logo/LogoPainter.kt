package com.tetherlut.app.logo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import com.tetherlut.edit.logo.LogoLayout
import com.tetherlut.edit.store.LogoSettings

object LogoPainter {
    /** Vẽ [logo] lên [target] (phải đổi được) theo [LogoLayout.rect], độ đậm `opacityPct`. */
    fun draw(target: Bitmap, logo: Bitmap, s: LogoSettings) {
        val r = LogoLayout.rect(target.width, target.height, logo.width, logo.height, s)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = s.opacityPct * 255 / 100 }
        Canvas(target).drawBitmap(logo, null, Rect(r.x, r.y, r.x + r.w, r.y + r.h), paint)
    }
}
