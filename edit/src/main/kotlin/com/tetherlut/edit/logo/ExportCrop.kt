package com.tetherlut.edit.logo

import kotlinx.serialization.Serializable

/**
 * Khung cắt khi Lưu ảnh: Gốc, 4:5 (bài đăng Instagram/Facebook) hoặc 9:16 (Story, Reels, TikTok).
 * Ảnh dọc cắt theo [w]:[h]; ảnh ngang cắt theo [h]:[w] để không mất quá nửa ảnh.
 */
@Serializable
enum class ExportCrop(val w: Int, val h: Int, val labelVi: String) {
    ORIGINAL(0, 0, "Gốc"),
    FOUR_FIVE(4, 5, "4:5"),
    NINE_SIXTEEN(9, 16, "9:16"),
}

object ExportCropLayout {
    /** Khung cắt giữa ảnh [imageW]×[imageH]; null khi giữ nguyên (Gốc, hoặc ảnh đã đúng tỉ lệ). */
    fun rect(imageW: Int, imageH: Int, crop: ExportCrop): LogoRect? {
        if (crop == ExportCrop.ORIGINAL || imageW <= 0 || imageH <= 0) return null
        val (rw, rh) = if (imageH >= imageW) crop.w to crop.h else crop.h to crop.w
        // So sánh bằng số nguyên: imageW/imageH với rw/rh.
        val lhs = imageW.toLong() * rh
        val rhs = imageH.toLong() * rw
        val (w, h) = when {
            lhs > rhs -> ((imageH.toLong() * rw) / rh).toInt() to imageH // ảnh rộng hơn tỉ lệ: cắt hai bên
            lhs < rhs -> imageW to ((imageW.toLong() * rh) / rw).toInt() // ảnh cao hơn tỉ lệ: cắt trên dưới
            else -> return null
        }
        if (w == imageW && h == imageH) return null
        return LogoRect((imageW - w) / 2, (imageH - h) / 2, w.coerceAtLeast(1), h.coerceAtLeast(1))
    }

    /** Khóa đưa vào khóa render; null khi giữ nguyên ảnh. */
    fun key(crop: ExportCrop): String? = if (crop == ExportCrop.ORIGINAL) null else "crop=${crop.name}"
}
