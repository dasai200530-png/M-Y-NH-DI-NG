package com.tetherlut.edit.video

object VideoDuration {
    fun clampMs(ms: Int): Int {
        val rounded = ((ms.toLong() + 500) / 1000 * 1000).toInt()
        return rounded.coerceIn(VideoSpec.MIN_MS, VideoSpec.MAX_MS)
    }

    fun defaultMs(count: Int, style: VideoStyle): Int = clampMs(count * style.perItemMs)

    fun countProblem(count: Int): String? = when {
        count < VideoSpec.MIN_ITEMS -> "Chọn ít nhất ${VideoSpec.MIN_ITEMS} ảnh"
        count > VideoSpec.MAX_ITEMS -> "Chọn tối đa ${VideoSpec.MAX_ITEMS} ảnh"
        else -> null
    }
}
