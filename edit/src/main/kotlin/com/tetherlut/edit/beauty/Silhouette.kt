package com.tetherlut.edit.beauty

import kotlin.math.floor

/** Quét viền người trên mặt nạ lớp (người = lớp ≠ 0). */
object Silhouette {
    /**
     * Từ [from] (px của mặt nạ, tâm ô i là i + 0.5) theo hướng đơn vị [dir], bước 1 ô, tối đa [maxDist] ô, dừng ở
     * ô đầu tiên không phải người; trả tâm ô cuối cùng còn là người. Điểm đầu không phải người, hoặc không gặp
     * viền trong [maxDist] → null. Ngoài mặt nạ = không phải người.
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
            val person = cx in 0 until mask.w && cy in 0 until mask.h && mask.data[cy * mask.w + cx].toInt() != 0
            if (!person) return if (first) null else Vec2(lastX + 0.5f, lastY + 0.5f)
            first = false
            lastX = cx
            lastY = cy
            d += 1f
        }
        return null
    }
}
