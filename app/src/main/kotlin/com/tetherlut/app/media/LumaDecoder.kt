package com.tetherlut.app.media

import android.graphics.Bitmap
import java.io.File

/** Ảnh xám 8 bit (w*h byte), cạnh dài ≤ 1024, đã xoay theo EXIF. */
class LumaImage(val w: Int, val h: Int, val data: ByteArray)

object LumaDecoder {
    const val MAX_EDGE = 1024

    /** Cỡ đích: cạnh dài = min([maxEdge], cạnh dài hiện có), giữ tỉ lệ, mỗi cạnh ≥ 1. */
    fun targetSize(w: Int, h: Int, maxEdge: Int): Pair<Int, Int> {
        val long = maxOf(w, h)
        if (long <= maxEdge) return w to h
        val f = maxEdge.toDouble() / long
        return maxOf(1, Math.round(w * f).toInt()) to maxOf(1, Math.round(h * f).toInt())
    }

    /** Giải mã nhỏ (đã xoay theo EXIF) rồi đổi sang luma `0.299r + 0.587g + 0.114b`; null nếu không đọc được. */
    fun decode(file: File): LumaImage? {
        val bmp = try {
            // decodeSampled có thể trả tới ~2047 px: thu về đúng MAX_EDGE để độ nét so sánh được giữa các ảnh.
            val decoded = ImageLoader.decodeSampled(file, MAX_EDGE)
            val (tw, th) = targetSize(decoded.width, decoded.height, MAX_EDGE)
            if (tw == decoded.width && th == decoded.height) {
                decoded
            } else {
                val scaled = Bitmap.createScaledBitmap(decoded, tw, th, true)
                if (scaled !== decoded) decoded.recycle()
                scaled
            }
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
