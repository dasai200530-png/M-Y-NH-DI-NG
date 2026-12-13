package com.tetherlut.edit.video

object MuxInterleave {
    /** First index >= [from] whose pts is greater than [videoPtsUs] (or the size if none). */
    fun nextBatchEnd(audioPtsUs: LongArray, from: Int, videoPtsUs: Long): Int {
        var i = from
        while (i < audioPtsUs.size && audioPtsUs[i] <= videoPtsUs) i++
        return i
    }
}
