package com.tetherlut.edit.beauty

import kotlin.math.min
import kotlin.math.roundToInt

/** Mặt nạ người một kênh 0..255 trên lưới cạnh dài [SkinMask.LONG_EDGE] (cùng lưới và cùng phép tính với `SkinMasks.person`). */
class PersonMask(val w: Int, val h: Int, val values: ByteArray) {
    init {
        require(values.size.toLong() == w.toLong() * h) { "mask size mismatch" }
    }

    companion object {
        private const val BLUR_RADIUS = 2

        /** Mọi lớp khác nền (0) là người: lấy mẫu gần nhất lên lưới 512, làm mềm box r2 một lượt. `SkinMask.build` dùng đúng hàm này. */
        fun from(cat: CategoryMask, imageW: Int, imageH: Int): PersonMask {
            val (w, h) = SkinMask.gridSize(imageW, imageH)
            val pm = FloatArray(w * h)
            for (y in 0 until h) {
                val sy = min(cat.h - 1, ((y + 0.5f) * cat.h / h).toInt())
                for (x in 0 until w) {
                    val sx = min(cat.w - 1, ((x + 0.5f) * cat.w / w).toInt())
                    pm[y * w + x] = if (cat.data[sy * cat.w + sx].toInt() != 0) 1f else 0f
                }
            }
            SkinMask.boxBlur(pm, w, h, BLUR_RADIUS)
            return PersonMask(w, h, ByteArray(w * h) { (pm[it].coerceIn(0f, 1f) * 255f).roundToInt().toByte() })
        }

        fun of(m: SkinMasks): PersonMask = PersonMask(m.w, m.h, m.person)
    }
}
