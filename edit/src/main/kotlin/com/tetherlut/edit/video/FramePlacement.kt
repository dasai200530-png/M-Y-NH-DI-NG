package com.tetherlut.edit.video

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class PxRect(val x: Int, val y: Int, val w: Int, val h: Int)

data class Placement(val foreground: PxRect, val backdrop: PxRect?)

object FramePlacement {
    private fun scaled(imgW: Int, imgH: Int, scale: Double, boxW: Int, boxH: Int): PxRect {
        val w = (imgW * scale).roundToInt()
        val h = (imgH * scale).roundToInt()
        return PxRect((boxW - w) / 2, (boxH - h) / 2, w, h)
    }

    private fun cover(imgW: Int, imgH: Int, w: Int, h: Int): PxRect =
        scaled(imgW, imgH, max(w.toDouble() / imgW, h.toDouble() / imgH), w, h)

    fun place(
        imgW: Int,
        imgH: Int,
        mode: FitMode,
        prepW: Int = VideoSpec.PREP_W,
        prepH: Int = VideoSpec.PREP_H,
    ): Placement {
        require(imgW > 0 && imgH > 0)
        return when (mode) {
            FitMode.COVER -> Placement(cover(imgW, imgH, prepW, prepH), null)
            FitMode.FIT_BLUR -> {
                val boxW = (prepW / VideoSpec.ZOOM_MARGIN.toDouble()).roundToInt()
                val boxH = (prepH / VideoSpec.ZOOM_MARGIN.toDouble()).roundToInt()
                val scale = min(boxW.toDouble() / imgW, boxH.toDouble() / imgH)
                val fg = scaled(imgW, imgH, scale, prepW, prepH)
                Placement(fg, cover(imgW, imgH, prepW, prepH))
            }
        }
    }

    fun renderLongEdge(imgW: Int, imgH: Int, mode: FitMode): Int {
        val fg = place(imgW, imgH, mode).foreground
        return min(max(fg.w, fg.h), max(imgW, imgH))
    }
}
