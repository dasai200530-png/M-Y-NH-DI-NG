package com.tetherlut.app.ui.collage

import com.tetherlut.edit.session.CollageSlot
import com.tetherlut.edit.template.CollageLayout
import com.tetherlut.edit.template.Template
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Toán chạm thuần của màn ghép (không Android): chọn ô, kéo, phóng. */
object CollageGestures {
    private const val EPS = 1e-3f

    /**
     * Số ô (`slot`) của ô trên cùng chứa điểm `(x, y)` khi mẫu được vẽ vừa khít khung `viewW × viewH`; tính cả xoay
     * quanh tâm ô. Ô vẽ sau nằm trên ô vẽ trước. Ngoài mọi ô thì null.
     */
    fun hitCell(t: Template, viewW: Float, viewH: Float, x: Float, y: Float): Int? {
        for (cell in t.cells.asReversed()) {
            val w = cell.w * viewW
            val h = cell.h * viewH
            val cx = cell.x * viewW + w / 2f
            val cy = cell.y * viewH + h / 2f
            val (lx, ly) = toCellFrame(x - cx, y - cy, cell.rotation)
            if (abs(lx) <= w / 2f && abs(ly) <= h / 2f) return cell.slot
        }
        return null
    }

    /** Đưa vectơ `(dx, dy)` trong khung hình về hệ của ô đã xoay [rotationDeg] độ (quay ngược). */
    fun toCellFrame(dx: Float, dy: Float, rotationDeg: Float): Pair<Float, Float> {
        if (rotationDeg == 0f) return dx to dy
        val r = Math.toRadians(rotationDeg.toDouble())
        val c = cos(r).toFloat()
        val s = sin(r).toFloat()
        return (dx * c + dy * s) to (-dx * s + dy * c)
    }

    /**
     * Kéo ảnh của [slot] đi `(dxPx, dyPx)` điểm ảnh của ô `cellW × cellH` (ảnh `imgW × imgH`). Ảnh đi sang phải d thì
     * `panX` giảm `2·d/free`; trục không còn chỗ dịch thì giữ nguyên; kết quả kẹp −1..1.
     */
    fun applyDrag(slot: CollageSlot, dxPx: Float, dyPx: Float, cellW: Float, cellH: Float, imgW: Float, imgH: Float): CollageSlot {
        if (imgW <= 0f || imgH <= 0f || cellW <= 0f || cellH <= 0f) return slot
        val scale = maxOf(cellW / imgW, cellH / imgH) * slot.zoom.coerceIn(1f, CollageLayout.MAX_ZOOM)
        val freeX = imgW * scale - cellW
        val freeY = imgH * scale - cellH
        val panX = if (freeX > EPS) (slot.panX - 2f * dxPx / freeX).coerceIn(-1f, 1f) else slot.panX
        val panY = if (freeY > EPS) (slot.panY - 2f * dyPx / freeY).coerceIn(-1f, 1f) else slot.panY
        return slot.copy(panX = panX, panY = panY)
    }

    fun applyZoom(slot: CollageSlot, factor: Float): CollageSlot =
        slot.copy(zoom = (slot.zoom * factor).coerceIn(1f, CollageLayout.MAX_ZOOM))
}
