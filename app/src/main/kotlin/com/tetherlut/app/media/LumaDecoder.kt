package com.tetherlut.app.media

import java.io.File

/** Ảnh xám 8 bit (w*h byte), cạnh dài ≤ 1024, đã xoay theo EXIF. */
class LumaImage(val w: Int, val h: Int, val data: ByteArray)

object LumaDecoder {
    const val MAX_EDGE = 1024

    /** Giải mã nhỏ (đã xoay theo EXIF) rồi đổi sang luma `0.299r + 0.587g + 0.114b`; null nếu không đọc được. */
    fun decode(file: File): LumaImage? {
        val bmp = try {
            ImageLoader.decodeSampled(file, MAX_EDGE)
        } catch (e: Exception) {
            return null
        } catch (e: OutOfMemoryError) {
            return null
        }
        try {
            val w = bmp.width
            val h = bmp.height
            val px = IntArray(w * h)
            bmp.getPixels(px, 0, w, 0, 0, w, h)
            val out = ByteArray(w * h)
            for (i in px.indices) {
                val c = px[i]
                val y = 0.299f * ((c shr 16) and 0xFF) + 0.587f * ((c shr 8) and 0xFF) + 0.114f * (c and 0xFF)
                out[i] = (y + 0.5f).toInt().coerceIn(0, 255).toByte()
            }
            return LumaImage(w, h, out)
        } finally {
            bmp.recycle()
        }
    }
}
