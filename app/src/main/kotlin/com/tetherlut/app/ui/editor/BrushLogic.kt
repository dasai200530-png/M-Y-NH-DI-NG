package com.tetherlut.app.ui.editor

import com.tetherlut.app.beauty.InpaintMask
import com.tetherlut.app.render.ViewportMath
import com.tetherlut.edit.PushStroke
import com.tetherlut.edit.RestoreDot
import com.tetherlut.edit.beauty.BeautyMath
import com.tetherlut.edit.beauty.BeautyPlan
import com.tetherlut.edit.beauty.BeautyPlanner
import com.tetherlut.edit.beauty.LegRemap
import com.tetherlut.edit.beauty.Vec2
import com.tetherlut.edit.session.SessionOps
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Một nét tô vùng xóa: các điểm (px của ảnh xem trước) và bán kính [r] (px của ảnh). */
class MaskStroke(val r: Float, val points: List<Vec2>)

/** Khung bao theo ô: [left, right) x [top, bottom). */
data class PixelBounds(val left: Int, val top: Int, val right: Int, val bottom: Int)

/**
 * Phép đổi giữa tọa độ màn hình (px của khung xem) và ảnh (px của ảnh xem trước, đã xoay theo EXIF nên không còn xoay
 * thêm) khi phóng/dời. Ảnh vừa khít khung (giữ tỷ lệ, canh giữa như PreviewRenderer) rồi nhân [zoom]; [panX]/[panY] là
 * độ dời tâm ảnh so với tâm khung, tính bằng px màn hình.
 */
data class ViewTransform(
    val viewW: Int,
    val viewH: Int,
    val imageW: Int,
    val imageH: Int,
    val zoom: Float = 1f,
    val panX: Float = 0f,
    val panY: Float = 0f,
) {
    /** Tỷ lệ vừa khít (px màn hình trên px ảnh) khi chưa phóng. */
    val fit: Float get() = min(viewW.toFloat() / imageW, viewH.toFloat() / imageH)

    /** Px màn hình trên px ảnh hiện tại. */
    val scale: Float get() = fit * zoom

    private val rect: FloatArray get() = ViewportMath.imageRect(viewW, viewH, imageW, imageH, zoom, panX, panY)

    fun toImage(sx: Float, sy: Float): Vec2 {
        val r = rect
        return Vec2((sx - r[0]) / scale, (sy - r[1]) / scale)
    }

    fun toScreen(ix: Float, iy: Float): Vec2 {
        val r = rect
        return Vec2(r[0] + ix * scale, r[1] + iy * scale)
    }

    /** Giới hạn zoom 1..8 và dời sao cho ảnh luôn phủ khung (chiều nhỏ hơn khung thì canh giữa). */
    fun clamped(): ViewTransform {
        val z = zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
        val sc = fit * z
        val maxX = max(0f, (imageW * sc - viewW) / 2f)
        val maxY = max(0f, (imageH * sc - viewH) / 2f)
        return copy(zoom = z, panX = panX.coerceIn(-maxX, maxX), panY = panY.coerceIn(-maxY, maxY))
    }

    /**
     * Cử chỉ hai ngón: tâm hai ngón đi từ [oldCentroid] tới [newCentroid] và khoảng cách nhân [zoomFactor]. Điểm ảnh
     * dưới [oldCentroid] đi theo tâm hai ngón tới [newCentroid].
     */
    fun withGesture(oldCentroid: Vec2, newCentroid: Vec2, zoomFactor: Float): ViewTransform {
        if (!(zoomFactor > 0f) || !zoomFactor.isFinite()) return this
        val ip = toImage(oldCentroid.x, oldCentroid.y)
        val z = (zoom * zoomFactor).coerceIn(MIN_ZOOM, MAX_ZOOM)
        val sc = fit * z
        return copy(
            zoom = z,
            panX = newCentroid.x - viewW / 2f - (ip.x - imageW / 2f) * sc,
            panY = newCentroid.y - viewH / 2f - (ip.y - imageH / 2f) * sc,
        ).clamped()
    }

    companion object {
        const val MIN_ZOOM = 1f
        const val MAX_ZOOM = 8f
    }
}

/** Logic thuần của các cọ (đẩy, khôi phục, tô vùng xóa); không dùng kiểu Android. */
object BrushLogic {
    /** Cỡ cọ trên màn hình (dp) ở hai đầu thanh "Cỡ cọ". */
    const val MIN_RADIUS_DP = 8f
    const val MAX_RADIUS_DP = 48f

    /** Chấm khôi phục cách nhau `r / 2` dọc nét kéo. */
    private const val RESTORE_SPACING = 0.5f

    /** Kẹp độ dời nét đẩy: |V| <= 0.5 R (công thức 6), như BeautyPlanner. */
    const val PUSH_CLAMP = BeautyPlanner.PUSH_CLAMP

    const val PUSH_FULL_MESSAGE = "Đã dùng hết 64 nét cọ đẩy – hãy hoàn tác bớt"
    const val RESTORES_FULL_MESSAGE = "Đã đủ 256 chấm khôi phục – hãy hoàn tác bớt"

    /** Thông báo khi ảnh đã có [count] nét đẩy và không còn chỗ (null = còn chỗ). */
    fun pushFullMessage(count: Int): String? = if (count >= SessionOps.MAX_PUSHES) PUSH_FULL_MESSAGE else null

    /**
     * Chấm khôi phục thực sự ghi được khi ảnh đã có [count] chấm: (chấm giữ lại, thông báo). Hết chỗ → không giữ chấm
     * nào; nét quá dài bị cắt → giữ phần vừa chỗ; cả hai đều có thông báo.
     */
    fun restorePlan(count: Int, dots: List<RestoreDot>): Pair<List<RestoreDot>, String?> {
        val room = SessionOps.MAX_RESTORES - count
        return when {
            dots.isEmpty() -> dots to null
            room <= 0 -> emptyList<RestoreDot>() to RESTORES_FULL_MESSAGE
            dots.size > room -> dots.take(room) to RESTORES_FULL_MESSAGE
            else -> dots to null
        }
    }

    /** Bán kính cọ trên màn hình (px) từ vị trí thanh [size] 0..1 và mật độ màn hình [density]. */
    fun radiusScreenPx(size: Float, density: Float): Float {
        val t = if (size.isNaN()) 0f else size.coerceIn(0f, 1f)
        return (MIN_RADIUS_DP + (MAX_RADIUS_DP - MIN_RADIUS_DP) * t) * density
    }

    /** Điểm [p] (px ảnh đang xem, đã kéo chân) về không gian p1 của ops: y -> `BeautyMath.legInverse`, x giữ nguyên. */
    fun toP1(p: Vec2, legs: LegRemap?, imageH: Int): Vec2 =
        if (legs == null || imageH <= 0) p else Vec2(p.x, BeautyMath.legInverse(p.y, legs, imageH))

    /** Khi tô vùng xóa, ảnh xem trước bỏ kế hoạch làm đẹp (nét đỏ nằm trên toạ độ gốc mà InpaintRunner dùng). */
    fun previewBeauty(plan: BeautyPlan?, tool: BrushTool?): BeautyPlan? = if (tool == BrushTool.ERASE) null else plan

    /**
     * Một nét đẩy từ [startScreen] tới [endScreen] (px của ảnh [imageW]x[imageH]) với bán kính [rPx] (px ảnh): tâm chuẩn hóa theo
     * (W,H), r và V theo cạnh dài, |V| kẹp ở PUSH_CLAMP R. Không dời (hoặc đầu vào lỗi) → null.
     */
    fun pushStroke(startScreen: Vec2, endScreen: Vec2, rPx: Float, imageW: Int, imageH: Int, legs: LegRemap? = null): PushStroke? {
        if (imageW <= 0 || imageH <= 0 || !(rPx > 0f) || !rPx.isFinite()) return null
        // I2: nét vẽ trên ảnh đã kéo chân; ops chạy trong không gian p1 nên đổi đầu và cuối riêng, V = end' - start'.
        val start = toP1(startScreen, legs, imageH)
        val end = toP1(endScreen, legs, imageH)
        var vx = end.x - start.x
        var vy = end.y - start.y
        if (!vx.isFinite() || !vy.isFinite() || !start.x.isFinite() || !start.y.isFinite()) return null
        val len = hypot(vx, vy)
        if (len < 1e-3f) return null
        val cap = PUSH_CLAMP * rPx
        if (len > cap) {
            vx *= cap / len
            vy *= cap / len
        }
        val l = max(imageW, imageH).toFloat()
        return PushStroke(start.x / imageW, start.y / imageH, rPx / l, vx / l, vy / l)
    }

    /**
     * Chấm khôi phục dọc đường [path] (px ảnh), cách nhau `rPx / 2` theo chiều dài cung, bắt đầu từ điểm đầu; r chuẩn
     * hóa theo cạnh dài. Cắt ở [room] chấm (mặc định = trần của ảnh).
     */
    fun restoreDots(
        path: List<Vec2>,
        rPx: Float,
        imageW: Int,
        imageH: Int,
        room: Int = SessionOps.MAX_RESTORES,
        legs: LegRemap? = null,
    ): List<RestoreDot> {
        if (path.isEmpty() || room <= 0 || imageW <= 0 || imageH <= 0 || !(rPx > 0f) || !rPx.isFinite()) return emptyList()
        val l = max(imageW, imageH).toFloat()
        val limit = min(room, SessionOps.MAX_RESTORES)
        val step = rPx * RESTORE_SPACING
        val out = ArrayList<RestoreDot>()
        fun add(screenPt: Vec2) {
            val p = toP1(screenPt, legs, imageH)   // I2: từng chấm đổi riêng về không gian p1
            if (out.size < limit && p.x.isFinite() && p.y.isFinite()) out += RestoreDot(p.x / imageW, p.y / imageH, rPx / l)
        }
        add(path[0])
        var carry = 0f // quãng đường đã đi từ chấm cuối
        for (i in 1 until path.size) {
            val a = path[i - 1]
            val b = path[i]
            val seg = hypot(b.x - a.x, b.y - a.y)
            if (!(seg > 0f) || !seg.isFinite()) continue
            var d = step - carry
            while (d <= seg + 1e-4f && out.size < limit) {
                val t = (d / seg).coerceIn(0f, 1f)
                add(Vec2(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t))
                d += step
            }
            carry = seg - (d - step)
            if (out.size >= limit) break
        }
        return out
    }

    /**
     * Tô [strokes] (px ảnh) thành mặt nạ [w]x[h] (byte 255 = xóa) trên lưới của ảnh xem trước: hợp các "viên thuốc"
     * (đoạn + bán kính), tính theo tâm ô.
     */
    fun rasterize(strokes: List<MaskStroke>, w: Int, h: Int): InpaintMask {
        val data = ByteArray(w * h)
        for (s in strokes) {
            val pts = s.points
            if (pts.isEmpty() || !(s.r > 0f)) continue
            if (pts.size == 1) {
                capsule(data, w, h, pts[0], pts[0], s.r)
                continue
            }
            for (i in 1 until pts.size) {
                // Đoạn dài chia nhỏ ≤ r để khung bao mỗi lần tô nhỏ.
                val a = pts[i - 1]
                val b = pts[i]
                val n = max(1, ceil(hypot(b.x - a.x, b.y - a.y) / s.r).toInt())
                var prev = a
                for (k in 1..n) {
                    val t = k.toFloat() / n
                    val cur = Vec2(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
                    capsule(data, w, h, prev, cur, s.r)
                    prev = cur
                }
            }
        }
        return InpaintMask(w, h, data)
    }

    private fun capsule(data: ByteArray, w: Int, h: Int, a: Vec2, b: Vec2, r: Float) {
        if (!(a.x.isFinite() && a.y.isFinite() && b.x.isFinite() && b.y.isFinite())) return
        val x0 = max(0, floor(min(a.x, b.x) - r - 0.5f).toInt())
        val x1 = min(w - 1, ceil(max(a.x, b.x) + r - 0.5f).toInt())
        val y0 = max(0, floor(min(a.y, b.y) - r - 0.5f).toInt())
        val y1 = min(h - 1, ceil(max(a.y, b.y) + r - 0.5f).toInt())
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len2 = dx * dx + dy * dy
        val r2 = r * r
        for (j in y0..y1) {
            val py = j + 0.5f
            for (i in x0..x1) {
                val px = i + 0.5f
                val t = if (len2 > 0f) (((px - a.x) * dx + (py - a.y) * dy) / len2).coerceIn(0f, 1f) else 0f
                val qx = px - (a.x + dx * t)
                val qy = py - (a.y + dy * t)
                if (qx * qx + qy * qy <= r2) data[j * w + i] = -1
            }
        }
    }

    /** Khung bao của các ô khác 0; mặt nạ trống → null. */
    fun bounds(mask: InpaintMask): PixelBounds? {
        var left = mask.w
        var top = mask.h
        var right = -1
        var bottom = -1
        for (j in 0 until mask.h) {
            val row = j * mask.w
            for (i in 0 until mask.w) {
                if (mask.data[row + i].toInt() != 0) {
                    if (i < left) left = i
                    if (i > right) right = i
                    if (j < top) top = j
                    bottom = j
                }
            }
        }
        return if (right < 0) null else PixelBounds(left, top, right + 1, bottom + 1)
    }
}
