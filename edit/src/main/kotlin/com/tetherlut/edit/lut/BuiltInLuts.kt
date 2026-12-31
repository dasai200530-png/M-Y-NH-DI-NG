package com.tetherlut.edit.lut

object BuiltInLuts {
    private const val SIZE = 33

    val all: List<Pair<String, CubeLut>> by lazy {
        listOf(
            "Ấm áp" to build("Ấm áp") { r, g, b -> floatArrayOf(r * 1.06f, g, b * 0.94f) },
            "Mát lạnh" to build("Mát lạnh") { r, g, b -> floatArrayOf(r * 0.94f, g, b * 1.06f) },
            "Film nhạt" to build("Film nhạt") { r, g, b ->
                val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val k = 0.85f
                floatArrayOf(
                    lift(luma + (r - luma) * k),
                    lift(luma + (g - luma) * k),
                    lift(luma + (b - luma) * k),
                )
            },
            "Tương phản cao" to build("Tương phản cao") { r, g, b ->
                floatArrayOf(sCurve(r), sCurve(g), sCurve(b))
            },
            "Đen trắng" to build("Đen trắng") { r, g, b ->
                val y = 0.2126f * r + 0.7152f * g + 0.0722f * b
                floatArrayOf(y, y, y)
            },
        )
    }

    /** Nâng điểm đen lên 0.06. */
    private fun lift(c: Float): Float = 0.06f + c * 0.94f

    /** Đường cong S: smoothstep trộn 60% với đường thẳng. */
    private fun sCurve(c: Float): Float {
        val s = c * c * (3f - 2f * c)
        return c + (s - c) * 0.6f
    }

    internal fun build(title: String, size: Int = SIZE, f: (Float, Float, Float) -> FloatArray): CubeLut {
        val data = FloatArray(size * size * size * 3)
        var i = 0
        for (b in 0 until size) for (g in 0 until size) for (r in 0 until size) {
            val v = f(r / (size - 1f), g / (size - 1f), b / (size - 1f))
            for (ch in 0 until 3) data[i++] = v[ch].coerceIn(0f, 1f)
        }
        return CubeLut(size, data, floatArrayOf(0f, 0f, 0f), floatArrayOf(1f, 1f, 1f), title)
    }
}
