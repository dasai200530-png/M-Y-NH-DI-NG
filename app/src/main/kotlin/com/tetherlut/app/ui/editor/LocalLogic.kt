package com.tetherlut.app.ui.editor

import com.tetherlut.edit.beauty.Vec2
import com.tetherlut.edit.effects.LocalKind
import com.tetherlut.edit.effects.LocalMask
import com.tetherlut.edit.effects.LocalStroke
import com.tetherlut.edit.effects.StrokeMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Tay cầm của một vùng chỉnh cục bộ trên khung xem. */
enum class LocalHandle { MOVE, RADIUS_X, RADIUS_Y, POINT_A, POINT_B }

/** Tay cầm trúng: vùng [index], loại [handle]. */
data class LocalHit(val index: Int, val handle: LocalHandle)

/** Logic thuần của chỉnh cục bộ trên ảnh xem trước (không dùng kiểu Android), đổi tọa độ qua [ViewTransform]. */
object LocalLogic {
    /** Vị trí màn hình của điểm chuẩn hóa (u, v) của ảnh. */
    fun screen(t: ViewTransform, u: Float, v: Float): Vec2 = t.toScreen(u * t.imageW, v * t.imageH)

    /**
     * Các tay cầm của [m] trên màn hình; vùng không chọn chỉ có tay cầm dời ([LocalHandle.MOVE]). Vùng tự vẽ chưa có nét
     * nào thì không có tay cầm.
     */
    fun handles(t: ViewTransform, m: LocalMask, selected: Boolean): List<Pair<LocalHandle, Vec2>> {
        val move = when (m.kind) {
            LocalKind.LINEAR -> screen(t, (m.ax + m.bx) / 2f, (m.ay + m.by) / 2f)
            LocalKind.DRAWN -> drawnCenter(m)?.let { screen(t, it.x + m.ax, it.y + m.ay) } ?: return emptyList()
            else -> screen(t, m.ax, m.ay)
        }
        val rest = if (!selected) emptyList() else when (m.kind) {
            LocalKind.RADIAL, LocalKind.RECT, LocalKind.DIAMOND -> {
                val rx = m.bx * t.imageW * t.scale
                val ry = m.by * t.imageH * t.scale
                val (c, s) = axis(m)
                listOf(
                    LocalHandle.RADIUS_X to Vec2(move.x + c * rx, move.y + s * rx),
                    LocalHandle.RADIUS_Y to Vec2(move.x + s * ry, move.y - c * ry),
                )
            }
            LocalKind.LINEAR -> listOf(LocalHandle.POINT_A to screen(t, m.ax, m.ay), LocalHandle.POINT_B to screen(t, m.bx, m.by))
            LocalKind.BAND -> listOf(LocalHandle.POINT_B to screen(t, m.bx, m.by))
            LocalKind.DRAWN -> emptyList()
        }
        return listOf(LocalHandle.MOVE to move) + rest
    }

    /** cos, sin của góc xoay vùng. */
    private fun axis(m: LocalMask): Pair<Float, Float> {
        val a = m.angle * (PI.toFloat() / 180f)
        return cos(a) to sin(a)
    }

    /** Giữa khung bao các nét tô và khoanh (chưa kể đoạn dời); null khi chưa vẽ gì. */
    private fun drawnCenter(m: LocalMask): Vec2? {
        val pts = m.strokes.filter { it.mode != StrokeMode.ERASE }.flatMap { it.points().toList().chunked(2) }
        if (pts.isEmpty()) return null
        return Vec2((pts.minOf { it[0] } + pts.maxOf { it[0] }) / 2f, (pts.minOf { it[1] } + pts.maxOf { it[1] }) / 2f)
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
            LocalHandle.RADIUS_X, LocalHandle.RADIUS_Y -> {
                val o = screen(t, start.ax, start.ay)
                val (c, s) = axis(start)
                if (h == LocalHandle.RADIUS_X) {
                    start.copy(bx = abs(c * (sx - o.x) + s * (sy - o.y)) / pw).clamped()
                } else {
                    start.copy(by = abs(c * (sy - o.y) - s * (sx - o.x)) / ph).clamped()
                }
            }
            LocalHandle.POINT_A -> start.copy(ax = start.ax + dx, ay = start.ay + dy).clamped()
            LocalHandle.POINT_B -> start.copy(bx = start.bx + dx, by = start.by + dy).clamped()
        }
    }

    /** Nhãn ngắn của vùng thứ [index] (0-based). */
    fun label(m: LocalMask, index: Int): String = "${name(m.kind)} ${index + 1}"

    private fun name(k: LocalKind) = when (k) {
        LocalKind.RADIAL -> "Tròn"
        LocalKind.LINEAR -> "Dải"
        LocalKind.RECT -> "Chữ nhật"
        LocalKind.DIAMOND -> "Thoi"
        LocalKind.BAND -> "Vệt"
        LocalKind.DRAWN -> "Vẽ"
    }

    /**
     * Nét vừa vẽ thành nét của vùng: [pts] theo điểm ảnh của ảnh [w] x [h], [r] = bán kính cọ (điểm ảnh). Vùng đã dời thì
     * trừ đoạn dời, để nét nằm đúng dưới ngón tay. Khoanh một chấm không thành vùng.
     */
    fun stroke(m: LocalMask, mode: StrokeMode, pts: List<Vec2>, r: Float, w: Int, h: Int): LocalStroke? {
        if (w <= 0 || h <= 0 || (mode == StrokeMode.FILL && pts.size < 3)) return null
        val uv = FloatArray(2 * pts.size) { if (it % 2 == 0) pts[it / 2].x / w - m.ax else pts[it / 2].y / h - m.ay }
        return LocalStroke.of(mode, r / maxOf(w, h), uv)
    }
}
