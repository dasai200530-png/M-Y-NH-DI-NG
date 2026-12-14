package com.tetherlut.app.ui.editor

import com.tetherlut.edit.beauty.Vec2
import com.tetherlut.edit.effects.LocalKind
import com.tetherlut.edit.effects.LocalMask
import kotlin.math.abs
import kotlin.math.hypot

/** Tay cầm của một vùng chỉnh cục bộ trên khung xem. */
enum class LocalHandle { MOVE, RADIUS_X, RADIUS_Y, POINT_A, POINT_B }

/** Tay cầm trúng: vùng [index], loại [handle]. */
data class LocalHit(val index: Int, val handle: LocalHandle)

/** Logic thuần của chỉnh cục bộ trên ảnh xem trước (không dùng kiểu Android), đổi tọa độ qua [ViewTransform]. */
object LocalLogic {
    /** Vị trí màn hình của điểm chuẩn hóa (u, v) của ảnh. */
    fun screen(t: ViewTransform, u: Float, v: Float): Vec2 = t.toScreen(u * t.imageW, v * t.imageH)

    /** Các tay cầm của [m] trên màn hình; vùng không chọn chỉ có tay cầm dời ([LocalHandle.MOVE]). */
    fun handles(t: ViewTransform, m: LocalMask, selected: Boolean): List<Pair<LocalHandle, Vec2>> = when (m.kind) {
        LocalKind.RADIAL -> {
            val c = screen(t, m.ax, m.ay)
            if (!selected) {
                listOf(LocalHandle.MOVE to c)
            } else {
                listOf(
                    LocalHandle.MOVE to c,
                    LocalHandle.RADIUS_X to screen(t, m.ax + m.bx, m.ay),
                    LocalHandle.RADIUS_Y to screen(t, m.ax, m.ay - m.by),
                )
            }
        }
        LocalKind.LINEAR -> {
            val mid = screen(t, (m.ax + m.bx) / 2f, (m.ay + m.by) / 2f)
            if (!selected) {
                listOf(LocalHandle.MOVE to mid)
            } else {
                listOf(
                    LocalHandle.POINT_A to screen(t, m.ax, m.ay),
                    LocalHandle.POINT_B to screen(t, m.bx, m.by),
                    LocalHandle.MOVE to mid,
                )
            }
        }
    }

    /**
     * Tay cầm gần chỗ chạm ([sx], [sy]) nhất trong bán kính [reach] px: ưu tiên vùng đang chọn [selected], rồi tới
     * tay cầm dời của các vùng khác (chạm vào đó là chọn vùng đó). null = không trúng gì.
     */
    fun hit(t: ViewTransform, masks: List<LocalMask>, selected: Int?, sx: Float, sy: Float, reach: Float): LocalHit? {
        fun nearest(i: Int, sel: Boolean): Pair<LocalHit, Float>? = handles(t, masks[i], sel)
            .map { (h, p) -> LocalHit(i, h) to hypot(p.x - sx, p.y - sy) }
            .filter { it.second <= reach }
            .minByOrNull { it.second }
        if (selected != null && selected in masks.indices) nearest(selected, true)?.let { return it.first }
        return masks.indices.filter { it != selected }.mapNotNull { nearest(it, false) }.minByOrNull { it.second }?.first
    }

    /**
     * Vùng sau khi kéo tay cầm [h] của [start]: ngón đi từ ([downX], [downY]) tới ([sx], [sy]) trên màn hình.
     * Dời tính theo độ dời của ngón, bán kính theo vị trí ngón so với tâm; kết quả đã kẹp.
     */
    fun drag(t: ViewTransform, start: LocalMask, h: LocalHandle, downX: Float, downY: Float, sx: Float, sy: Float): LocalMask {
        val pw = t.imageW * t.scale
        val ph = t.imageH * t.scale
        if (pw <= 0f || ph <= 0f) return start
        val dx = (sx - downX) / pw
        val dy = (sy - downY) / ph
        return when (h) {
            LocalHandle.MOVE -> start.moved(dx, dy)
            LocalHandle.RADIUS_X -> {
                val c = screen(t, start.ax, start.ay)
                start.copy(bx = abs(sx - c.x) / pw).clamped()
            }
            LocalHandle.RADIUS_Y -> {
                val c = screen(t, start.ax, start.ay)
                start.copy(by = abs(sy - c.y) / ph).clamped()
            }
            LocalHandle.POINT_A -> start.copy(ax = start.ax + dx, ay = start.ay + dy).clamped()
            LocalHandle.POINT_B -> start.copy(bx = start.bx + dx, by = start.by + dy).clamped()
        }
    }

    /** Nhãn ngắn của vùng thứ [index] (0-based). */
    fun label(m: LocalMask, index: Int): String =
        (if (m.kind == LocalKind.RADIAL) "Tròn " else "Dải ") + (index + 1)
}
