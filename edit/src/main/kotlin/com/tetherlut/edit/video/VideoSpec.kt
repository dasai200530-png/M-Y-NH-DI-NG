package com.tetherlut.edit.video

/** Hằng số cố định của video ngắn 9:16. */
object VideoSpec {
    const val WIDTH = 1080
    const val HEIGHT = 1920
    const val FPS = 30
    const val VIDEO_BITRATE = 8_000_000
    const val I_FRAME_INTERVAL_S = 1
    const val MIN_MS = 15_000
    const val MAX_MS = 30_000
    const val MIN_ITEMS = 3
    const val MAX_ITEMS = 20
    const val ZOOM_MARGIN = 1.15f
    const val PREP_W = 1242
    const val PREP_H = 2208
    const val FADE_IN_MS = 400
    const val FADE_OUT_MS = 800
    const val AUDIO_BITRATE = 128_000
    const val MAX_MUSIC_BYTES = 104_857_600L

    fun estimatedBytes(totalMs: Int): Long =
        totalMs.toLong() * (VIDEO_BITRATE + AUDIO_BITRATE) / 8 / 1000
}

data class VideoSize(val width: Int, val height: Int) {
    companion object {
        /** 1080×1920 nếu bộ mã hóa hỗ trợ, nếu không 720×1280, nếu không null. */
        fun choose(isSupported: (width: Int, height: Int) -> Boolean): VideoSize? {
            if (isSupported(1080, 1920)) return VideoSize(1080, 1920)
            if (isSupported(720, 1280)) return VideoSize(720, 1280)
            return null
        }
    }
}
