package com.tetherlut.edit.crop

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlinx.serialization.Serializable

/**
 * Cắt và xoay thẳng của một tấm ảnh. [angle] (độ, −[MAX_ANGLE]..[MAX_ANGLE]) xoay ảnh quanh tâm rồi phóng vừa đủ để
 * không lộ góc đen ("khung thẳng", cùng cỡ ảnh gốc). [x], [y], [w], [h] là khung cắt trong khung thẳng đó, 0..1.
 * Cắt làm sau khi dựng màu và làm đẹp, nên nét đẩy, mảnh vá, mặt nạ người vẫn ở tọa độ ảnh gốc.
 */
@Serializable
data class PhotoCrop(
    val angle: Float = 0f,
    val x: Float = 0f,
    val y: Float = 0f,
    val w: Float = 1f,
    val h: Float = 1f,
) {
    val isIdentity: Boolean get() = angle == 0f && x == 0f && y == 0f && w == 1f && h == 1f

    val key: String get() = "crop=$angle,$x,$y,$w,$h"

    companion object {
        const val MAX_ANGLE = 15f

        /** Khung cắt nhỏ nhất, phần của cạnh ảnh. */
        const val MIN_SIZE = 0.1f
    }
}

/** Tỉ lệ khung cắt chọn sẵn; [ratio] = rộng/cao theo điểm ảnh, null = tự do, [ORIGINAL] = như ảnh. */
enum class CropAspect(val labelVi: String, val ratio: Float?) {
    FREE("Tự do", null),
    ORIGINAL("Gốc", null),
    SQUARE("1:1", 1f),
    FOUR_FIVE("4:5", 4f / 5f),
    THREE_TWO("3:2", 3f / 2f),
    TWO_THREE("2:3", 2f / 3f),
    SIXTEEN_NINE("16:9", 16f / 9f),
    NINE_SIXTEEN("9:16", 9f / 16f),
    ;

    fun ratioFor(imageW: Int, imageH: Int): Float? = if (this == ORIGINAL) imageW.toFloat() / imageH else ratio
}

/** Góc kéo khung: trên-trái, trên-phải, dưới-trái, dưới-phải. */
enum class CropCorner { TL, TR, BL, BR }

object CropMath {
    /** Hệ số phóng để ảnh [w]×[h] xoay [angleDeg] vẫn phủ kín khung [w]×[h]. */
    fun fillScale(angleDeg: Float, w: Int, h: Int): Float {
        if (w <= 0 || h <= 0) return 1f
        val t = Math.toRadians(abs(angleDeg).toDouble())
        val r = max(w.toDouble() / h, h.toDouble() / w)
        return (cos(t) + sin(t) * r).toFloat()
    }

    /**
     * Điểm (u, v) (px) của ảnh đã cắt ứng với điểm nào của ảnh gốc [w]×[h] (px). Bản Android vẽ bằng ma trận cùng
     * phép biến đổi; hàm này để thử và để tính.
     */
    fun sourcePoint(c: PhotoCrop, w: Int, h: Int, u: Float, v: Float): Pair<Float, Float> {
        val fx = c.x * w + u - w / 2f
        val fy = c.y * h + v - h / 2f
        val k = fillScale(c.angle, w, h)
        val t = Math.toRadians(c.angle.toDouble())
        // Ảnh được xoay +angle rồi phóng k: điểm khung → điểm gốc là xoay −angle, chia k.
        val sx = (fx * cos(t) + fy * sin(t)) / k
        val sy = (-fx * sin(t) + fy * cos(t)) / k
        return (sx + w / 2f).toFloat() to (sy + h / 2f).toFloat()
    }

    /** Khung cắt theo điểm ảnh của ảnh [w]×[h]: x, y, rộng, cao (ít nhất 1). */
    fun pixelRect(c: PhotoCrop, w: Int, h: Int): IntArray {
        val px = (c.x * w).toInt().coerceIn(0, w - 1)
        val py = (c.y * h).toInt().coerceIn(0, h - 1)
        val pw = (c.w * w).toInt().coerceIn(1, w - px)
        val ph = (c.h * h).toInt().coerceIn(1, h - py)
        return intArrayOf(px, py, pw, ph)
    }

    /** Khung lớn nhất có tỉ lệ [ratio] (rộng/cao, điểm ảnh) giữ tâm của [c], nằm trong ảnh. null = giữ nguyên. */
    fun withAspect(c: PhotoCrop, ratio: Float?, w: Int, h: Int): PhotoCrop {
        if (ratio == null || w <= 0 || h <= 0) return c
        val r = ratio * h / w // tỉ lệ theo đơn vị chuẩn hóa
        val cx = c.x + c.w / 2f
        val cy = c.y + c.h / 2f
        var nw = 1f
        var nh = nw / r
        if (nh > 1f) {
            nh = 1f
            nw = r
        }
        val x = (cx - nw / 2f).coerceIn(0f, 1f - nw)
        val y = (cy - nh / 2f).coerceIn(0f, 1f - nh)
        return c.copy(x = x, y = y, w = nw, h = nh)
    }

    /** Dời khung [dx], [dy] (chuẩn hóa), không ra ngoài ảnh. */
    fun move(c: PhotoCrop, dx: Float, dy: Float): PhotoCrop =
        c.copy(x = (c.x + dx).coerceIn(0f, 1f - c.w), y = (c.y + dy).coerceIn(0f, 1f - c.h))

    /**
     * Kéo góc [corner] tới điểm ([px], [py]) (chuẩn hóa); góc đối diện đứng yên. Có [ratio] thì giữ tỉ lệ (theo cạnh
     * dài hơn của lần kéo). Khung không nhỏ hơn [PhotoCrop.MIN_SIZE] và không ra ngoài ảnh.
     */
    fun dragCorner(c: PhotoCrop, corner: CropCorner, px: Float, py: Float, ratio: Float?, w: Int, h: Int): PhotoCrop {
        val left = corner == CropCorner.TL || corner == CropCorner.BL
        val top = corner == CropCorner.TL || corner == CropCorner.TR
        val ax = if (left) c.x + c.w else c.x // góc đứng yên
        val ay = if (top) c.y + c.h else c.y
        val maxW = if (left) ax else 1f - ax
        val maxH = if (top) ay else 1f - ay
        var nw = (if (left) ax - px else px - ax).coerceIn(PhotoCrop.MIN_SIZE, maxW)
        var nh = (if (top) ay - py else py - ay).coerceIn(PhotoCrop.MIN_SIZE, maxH)
        if (ratio != null && w > 0 && h > 0) {
            val r = ratio * h / w
            if (nw / r >= nh) nh = nw / r else nw = nh * r
            if (nh > maxH) {
                nh = maxH
                nw = nh * r
            }
            if (nw > maxW) {
                nw = maxW
                nh = nw / r
            }
        }
        val x = if (left) ax - nw else ax
        val y = if (top) ay - nh else ay
        return c.copy(x = x, y = y, w = nw, h = nh)
    }

    fun withAngle(c: PhotoCrop, angle: Float): PhotoCrop =
        c.copy(angle = (Math.round(angle.coerceIn(-PhotoCrop.MAX_ANGLE, PhotoCrop.MAX_ANGLE) * 10f) / 10f))

    /** Khung đã cắt có tỉ lệ rộng/cao bao nhiêu (điểm ảnh). */
    fun ratioOf(c: PhotoCrop, w: Int, h: Int): Float = if (h <= 0 || c.h <= 0f) 1f else (c.w * w) / (c.h * h)
}
