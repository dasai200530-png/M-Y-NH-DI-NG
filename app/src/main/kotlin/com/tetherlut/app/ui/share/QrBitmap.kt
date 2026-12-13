package com.tetherlut.app.ui.share

import android.graphics.Bitmap
import com.tetherlut.edit.qr.QrMatrix

object QrBitmap {
    /** QR đen trên trắng, mỗi ô là số nguyên điểm ảnh (cạnh ra ≤ [sizePx], tối thiểu một điểm mỗi ô). */
    fun render(m: QrMatrix, sizePx: Int): Bitmap {
        val cell = if (m.size == 0) 1 else (sizePx / m.size).coerceAtLeast(1)
        val dim = (m.size * cell).coerceAtLeast(1)
        val pixels = IntArray(dim * dim) { WHITE }
        for (y in 0 until m.size) {
            for (x in 0 until m.size) {
                if (!m[x, y]) continue
                for (dy in 0 until cell) {
                    val row = (y * cell + dy) * dim + x * cell
                    for (dx in 0 until cell) pixels[row + dx] = BLACK
                }
            }
        }
        val bmp = Bitmap.createBitmap(dim, dim, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, dim, 0, 0, dim, dim)
        return bmp
    }

    private const val BLACK = 0xFF000000.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()
}
