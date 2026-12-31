package com.tetherlut.edit.tablet

enum class PreviewSize(val longEdge: Int, val suffix: String) {
    SMALL(512, "s"),
    LARGE(2048, "l"),
}

object PreviewSizing {

    private val NAME_TAIL = Regex("""(\d+)_[sl]\.jpg""")

    /** Lũy thừa 2 lớn nhất sao cho cạnh dài sau khi giảm vẫn >= [longEdge]. */
    fun sampleSize(w: Int, h: Int, longEdge: Int): Int {
        val max = maxOf(w, h)
        var s = 1
        if (max <= 0 || longEdge <= 0) return s
        while (s <= Int.MAX_VALUE / 4 && max / (s * 2) >= longEdge) s *= 2
        return s
    }

    /** Thu nhỏ để cạnh dài <= [longEdge], không phóng to, mỗi cạnh >= 1. */
    fun fit(w: Int, h: Int, longEdge: Int): Pair<Int, Int> {
        val max = maxOf(w, h)
        if (max <= longEdge || max <= 0) return w to h
        val nw = (w.toLong() * longEdge / max).toInt().coerceAtLeast(1)
        val nh = (h.toLong() * longEdge / max).toInt().coerceAtLeast(1)
        return nw to nh
    }

    fun fileName(key: String, savedAtMs: Long, size: PreviewSize): String =
        "${key.replace(':', '_')}_${savedAtMs}_${size.suffix}.jpg"

    /** Cùng khóa, đúng mẫu tên nhưng `savedAtMs` khác → bản cũ cần xóa. */
    fun isStale(name: String, key: String, savedAtMs: Long): Boolean {
        val prefix = key.replace(':', '_') + "_"
        if (!name.startsWith(prefix)) return false
        val m = NAME_TAIL.matchEntire(name.substring(prefix.length)) ?: return false
        return m.groupValues[1] != savedAtMs.toString()
    }
}
