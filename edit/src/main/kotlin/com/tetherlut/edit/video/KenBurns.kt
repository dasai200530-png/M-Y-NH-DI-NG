package com.tetherlut.edit.video

/** Hình chữ nhật chuẩn hoá 0..1, gốc ở góc trên trái. */
data class NormRect(val left: Float, val top: Float, val right: Float, val bottom: Float)

enum class FitMode {
    COVER, FIT_BLUR;

    companion object {
        fun of(width: Int, height: Int, isCollage: Boolean): FitMode {
            if (isCollage || width <= 0 || height <= 0) return FIT_BLUR
            val aspect = width.toDouble() / height
            return if (aspect >= 0.45 && aspect <= 0.75) COVER else FIT_BLUR
        }
    }
}

object KenBurns {
    fun crop(motion: Motion, progress: Float, mode: FitMode): NormRect {
        val p = progress.coerceIn(0f, 1f)
        val z = motion.zoomFrom + (motion.zoomTo - motion.zoomFrom) * p
        val side = 1f / z
        var cx = motion.fromX + (motion.toX - motion.fromX) * p
        var cy = motion.fromY + (motion.toY - motion.fromY) * p
        if (mode == FitMode.FIT_BLUR) {
            cx = 0.5f
            cy = 0.5f
        }
        val half = side / 2f
        cx = cx.coerceIn(half, 1f - half)
        cy = cy.coerceIn(half, 1f - half)
        return NormRect(cx - half, cy - half, cx + half, cy + half)
    }
}
