package com.tetherlut.edit.film

import com.tetherlut.edit.video.PxRect
import kotlin.math.abs
import kotlin.math.roundToInt

/** Khung cắt theo tỉ lệ 0..1 của hình gốc, gốc tọa độ ở góc trên trái. */
data class UnitRect(val x0: Float, val y0: Float, val x1: Float, val y1: Float)

/** Lấy phần [src] của clip vẽ vào [dst] của khung; [backdrop] = phần làm nền mờ phủ cả khung, null khi không cần. */
data class FilmPlace(val src: UnitRect, val dst: PxRect, val backdrop: UnitRect?)

object FilmPlacement {
    /** Tỉ lệ lệch dưới mức này thì cắt mép một chút, không đáng để hiện nền mờ. */
    private const val SAME = 0.02

    fun place(w: Int, h: Int, frameW: Int, frameH: Int, fit: FilmFit, focusX: Float = 0.5f, focusY: Float = 0.5f): FilmPlace {
        require(w > 0 && h > 0 && frameW > 0 && frameH > 0)
        val clip = w.toDouble() / h
        val frame = frameW.toDouble() / frameH
        if (fit == FilmFit.FILL || abs(clip / frame - 1) < SAME) {
            return FilmPlace(cover(clip, frame, focusX, focusY), PxRect(0, 0, frameW, frameH), null)
        }
        val dst = if (clip > frame) {
            val dh = (frameW / clip).roundToInt()
            PxRect(0, (frameH - dh) / 2, frameW, dh)
        } else {
            val dw = (frameH * clip).roundToInt()
            PxRect((frameW - dw) / 2, 0, dw, frameH)
        }
        return FilmPlace(UnitRect(0f, 0f, 1f, 1f), dst, cover(clip, frame, 0.5f, 0.5f))
    }

    private fun cover(clip: Double, frame: Double, fx: Float, fy: Float): UnitRect = if (clip > frame) {
        val keep = (frame / clip).toFloat()
        val x = (1 - keep) * fx.coerceIn(0f, 1f)
        UnitRect(x, 0f, x + keep, 1f)
    } else {
        val keep = (clip / frame).toFloat()
        val y = (1 - keep) * fy.coerceIn(0f, 1f)
        UnitRect(0f, y, 1f, y + keep)
    }

    /** Clip rộng hơn khung (true: kéo ngang), hẹp hơn (false: kéo dọc), hay vừa khít (null: không có gì để kéo). */
    fun slidesSideways(w: Int, h: Int, frame: FilmFrame): Boolean? {
        val r = (w.toDouble() / h) / (frame.w.toDouble() / frame.h)
        return if (abs(r - 1) < SAME) null else r > 1
    }
}
