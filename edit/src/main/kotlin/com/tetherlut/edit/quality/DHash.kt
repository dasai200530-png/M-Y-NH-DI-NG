package com.tetherlut.edit.quality

/** dHash 64 bit: thu ảnh xám về 9x8, bit (y*8+x) = 1 khi p[x] < p[x+1]. */
object DHash {
    private const val COLS = 9
    private const val ROWS = 8

    fun of(luma: ByteArray, w: Int, h: Int): Long {
        val small = IntArray(COLS * ROWS)
        for (j in 0 until ROWS) {
            val y0 = j * h / ROWS
            val y1 = maxOf((j + 1) * h / ROWS, y0 + 1).coerceAtMost(h)
            for (i in 0 until COLS) {
                val x0 = i * w / COLS
                val x1 = maxOf((i + 1) * w / COLS, x0 + 1).coerceAtMost(w)
                var s = 0L
                var n = 0
                for (y in y0 until y1) for (x in x0 until x1) {
                    s += luma[y * w + x].toInt() and 0xFF
                    n++
                }
                small[j * COLS + i] = if (n == 0) 0 else (s / n).toInt()
            }
        }
        var bits = 0L
        for (y in 0 until ROWS) for (x in 0 until ROWS) {
            if (small[y * COLS + x] < small[y * COLS + x + 1]) bits = bits or (1L shl (y * 8 + x))
        }
        return bits
    }

    fun distance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)
}
