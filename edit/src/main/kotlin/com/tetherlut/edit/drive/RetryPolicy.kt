package com.tetherlut.edit.drive

object RetryPolicy {
    private const val BASE_MS = 30_000L
    private const val MAX_MS = 30L * 60_000L

    /** 30 s × 2^(attempts−1), trần 30 phút. */
    fun nextDelayMs(attempts: Int): Long {
        val exp = (attempts - 1).coerceIn(0, 20)
        return minOf(BASE_MS shl exp, MAX_MS)
    }
}
