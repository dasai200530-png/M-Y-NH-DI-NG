package com.tetherlut.edit.template

/** Vị trí vẽ ảnh trong ô: phóng [scale] rồi dịch góc trên trái ảnh đến `(dx, dy)` so với góc trên trái ô. */
data class Placement(val scale: Float, val dx: Float, val dy: Float)

object CollageLayout {
    const val MAX_ZOOM = 5f

    fun cellRect(cell: TemplateCell, w: Int, h: Int): FloatRect =
        FloatRect(cell.x * w, cell.y * h, cell.w * w, cell.h * h)

    /** Ảnh luôn phủ kín ô: `zoom` kẹp 1..5, `panX`/`panY` kẹp −1..1 (0 = giữa). */
    fun placement(
        cellW: Float, cellH: Float, imgW: Float, imgH: Float, zoom: Float, panX: Float, panY: Float,
    ): Placement {
        val scale = maxOf(cellW / imgW, cellH / imgH) * zoom.coerceIn(1f, MAX_ZOOM)
        val freeX = imgW * scale - cellW
        val freeY = imgH * scale - cellH
        return Placement(
            scale,
            -freeX / 2f * (1f + panX.coerceIn(-1f, 1f)) + 0f,
            -freeY / 2f * (1f + panY.coerceIn(-1f, 1f)) + 0f,
        )
    }
}
