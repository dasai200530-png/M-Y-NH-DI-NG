package com.tetherlut.edit.render

object ExportSizing {
    private const val HARD_CAP = 120_000_000L

    fun maxPixels(availBytes: Long): Long = minOf(availBytes / 4 / 3, HARD_CAP)

    /** Smallest power of two s such that the decoded long edge, ceil(max(width, height) / s), is <= maxEdge. */
    fun sampleForMaxEdge(width: Int, height: Int, maxEdge: Int): Int {
        val long = maxOf(width, height)
        var s = 1
        while ((long + s - 1) / s > maxEdge && s < (1 shl 30)) s *= 2
        return s
    }

    /** Smallest power of two s such that (width/s)*(height/s) <= maxPixels. */
    fun sampleSize(width: Int, height: Int, maxPixels: Long): Int {
        var s = 1
        while ((width / s).toLong() * (height / s) > maxPixels && s < (1 shl 30)) s *= 2
        return s
    }
}
