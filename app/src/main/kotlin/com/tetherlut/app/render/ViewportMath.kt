package com.tetherlut.app.render

import kotlin.math.min

/** Toán khung nhìn dùng chung cho PreviewRenderer (vẽ) và ViewTransform (chạm), để hai bên luôn khớp. */
object ViewportMath {
    /**
     * Hình chữ nhật của ảnh trên màn hình (px của khung, y xuống): (trái, trên, phải, dưới). Ảnh vừa khít khung, canh
     * giữa, nhân [zoom]; ([panX], [panY]) = độ dời tâm ảnh so với tâm khung.
     */
    fun imageRect(viewW: Int, viewH: Int, imageW: Int, imageH: Int, zoom: Float, panX: Float, panY: Float): FloatArray {
        val fit = min(viewW.toFloat() / imageW, viewH.toFloat() / imageH)
        val w = imageW * fit * zoom
        val h = imageH * fit * zoom
        val cx = viewW / 2f + panX
        val cy = viewH / 2f + panY
        return floatArrayOf(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
    }

    /** [imageRect] (px màn hình) → (trái, trên, phải, dưới) trong NDC (x phải, y lên) cho `posRect`. */
    fun ndcRect(r: FloatArray, viewW: Int, viewH: Int): FloatArray = floatArrayOf(
        2f * r[0] / viewW - 1f, 1f - 2f * r[1] / viewH, 2f * r[2] / viewW - 1f, 1f - 2f * r[3] / viewH,
    )
}
