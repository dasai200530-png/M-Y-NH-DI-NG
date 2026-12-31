package com.tetherlut.app.ui.settings

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import java.io.ByteArrayOutputStream

/** Ảnh nhỏ vẽ sẵn để thử model sửa ảnh: không bao giờ gửi ảnh của khách chỉ để thử khóa. */
internal object AiTestImage {
    private const val SIZE = 256

    /** (ảnh PNG, mask PNG). */
    fun make(): Pair<ByteArray, ByteArray> = png(0xFF87B5E0.toInt(), 0xFFF2C14E.toInt()) to png(Color.BLACK, Color.WHITE)

    private fun png(back: Int, dot: Int): ByteArray {
        val b = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        try {
            Canvas(b).apply {
                drawColor(back)
                drawCircle(SIZE / 2f, SIZE / 2f, SIZE / 6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dot })
            }
            return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        } finally {
            b.recycle()
        }
    }
}
