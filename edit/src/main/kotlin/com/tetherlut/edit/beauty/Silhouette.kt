package com.tetherlut.edit.beauty

import kotlin.math.floor

/** Quét viền người trên mặt nạ lớp (người = lớp ≠ 0). */
object Silhouette {
    /**
     * Từ [from] (px của mặt nạ, tâm ô i là i + 0.5) theo hướng đơn vị [dir], bước 1 ô, tối đa [maxDist] ô, dừng ở
     * ô đầu tiên không phải người; trả tâm ô cuối cùng còn là người. Điểm đầu không phải người, hoặc không gặp
     * viền trong [maxDist] → null. Ra khỏi mặt nạ khi còn là người (rìa khung ảnh) → null: rìa ảnh không phải viền người.
     */
    fun edge(mask: CategoryMask, from: Vec2, dir: Vec2, maxDist: Float): Vec2? {
        if (!(maxDist > 0f) || !maxDist.isFinite() || dir.length() < 1e-6f || !from.x.isFinite() || !from.y.isFinite() || !dir.x.isFinite() || !dir.y.isFinite()) return null
        var lastX = 0
        var lastY = 0
        var d = 0f
        var first = true
        while (d <= maxDist) {
            val cx = floor(from.x + dir.x * d).toInt()
            val cy = floor(from.y + dir.y * d).toInt()
            // The image border is not a body edge: leaving the mask while on a person gives no edge (I1).
            if (cx !in 0 until mask.w || cy !in 0 until mask.h) return null
            val person = mask.data[cy * mask.w + cx].toInt() != 0
            if (!person) return if (first) null else Vec2(lastX + 0.5f, lastY + 0.5f)
            first = false
            lastX = cx
            lastY = cy
            d += 1f
        }
        return null
    }

    /**
     * Khoảng cách (ô mặt nạ) từ viền [edge] (tâm ô người cuối) theo hướng đơn vị [dir] tới ô người kế tiếp (người
     * khác đứng gần), quét bước 1 ô tới tối đa [maxDist]; không gặp (hoặc ra ngoài mặt nạ) → null.
     * Ô mà [isOwn] (tâm ô, px mặt nạ) báo là chi của chính người đang xét (tay, chân sát thân) không tính là người khác.
     */
    fun gap(mask: CategoryMask, edge: Vec2, dir: Vec2, maxDist: Float, isOwn: (Float, Float) -> Boolean = { _, _ -> false }): Float? {
        if (!(maxDist > 0f) || !maxDist.isFinite() || dir.length() < 1e-6f || !edge.x.isFinite() || !edge.y.isFinite()) return null
        var d = 1f
        var left = false   // still inside the own person until the first background cell (oblique dirs)
        while (d <= maxDist) {
            val cx = floor(edge.x + dir.x * d).toInt()
            val cy = floor(edge.y + dir.y * d).toInt()
            if (cx !in 0 until mask.w || cy !in 0 until mask.h) return null
            val person = mask.data[cy * mask.w + cx].toInt() != 0
            if (!person) left = true else if (left && !isOwn(cx + 0.5f, cy + 0.5f)) return d
            d += 1f
        }
        return null
    }
}
