package com.tetherlut.edit.video

/** Which part of a song goes under the video, with its fades. Pure math, microseconds. */
data class MusicPlan(
    val startUs: Long,
    val lengthUs: Long,
    val fadeInUs: Long,
    val fadeOutUs: Long,
    val shorterThanVideo: Boolean,
) {
    fun totalFrames(sampleRate: Int): Long = lengthUs * sampleRate / 1_000_000L

    /** Linear gain for output frame [outFrame] (0-based within the trimmed clip). */
    fun gain(outFrame: Long, sampleRate: Int): Float {
        val total = totalFrames(sampleRate)
        if (outFrame < 0 || outFrame >= total) return 0f
        var g = 1f
        val inFrames = fadeInUs * sampleRate / 1_000_000L
        if (inFrames > 0 && outFrame < inFrames) g = minOf(g, outFrame.toFloat() / inFrames)
        val outFrames = fadeOutUs * sampleRate / 1_000_000L
        if (outFrames > 0 && outFrame >= total - outFrames) {
            g = minOf(g, (total - outFrame).toFloat() / outFrames)
        }
        return g
    }

    companion object {
        private const val MIN_US = 1_000_000L
        private const val FADE_IN_US = 300_000L
        private const val FADE_OUT_MAX_US = 2_000_000L

        fun of(musicDurationUs: Long, requestedStartUs: Long, videoDurationUs: Long): MusicPlan {
            val start = requestedStartUs.coerceIn(0L, maxOf(0L, musicDurationUs - MIN_US))
            val length = minOf(videoDurationUs, musicDurationUs - start).coerceAtLeast(0L)
            return MusicPlan(
                startUs = start,
                lengthUs = length,
                fadeInUs = if (start > 0) FADE_IN_US else 0L,
                fadeOutUs = minOf(FADE_OUT_MAX_US, length / 4),
                shorterThanVideo = length < videoDurationUs,
            )
        }

        fun problem(musicDurationUs: Long): String? =
            if (musicDurationUs < MIN_US) "File nhạc quá ngắn (dưới 1 giây)" else null
    }
}

object MusicTrim {
    /** Frames of a decoded chunk to keep (indices into the chunk); empty when none. */
    fun keep(chunkPtsUs: Long, chunkFrames: Int, sampleRate: Int, plan: MusicPlan, framesOut: Long): IntRange {
        val diffUs = plan.startUs - chunkPtsUs
        val skip = if (diffUs <= 0) 0L else (diffUs * sampleRate + 999_999L) / 1_000_000L
        val remaining = plan.totalFrames(sampleRate) - framesOut
        if (remaining <= 0 || skip >= chunkFrames) return IntRange.EMPTY
        val end = minOf(chunkFrames.toLong(), skip + remaining)
        return skip.toInt() until end.toInt()
    }
}
