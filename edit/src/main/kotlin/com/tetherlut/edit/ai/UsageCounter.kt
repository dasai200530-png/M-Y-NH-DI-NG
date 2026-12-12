package com.tetherlut.edit.ai

import kotlinx.serialization.Serializable

/** Gemini call counts for the current day and month. [day] is "yyyy-MM-dd", [month] "yyyy-MM". */
@Serializable
data class UsageData(
    val day: String = "",
    val dayCount: Int = 0,
    val month: String = "",
    val monthCount: Int = 0,
)

object UsageCounter {
    private fun monthOf(today: String) = today.take(7)

    /** Counts one call made on [today] ("yyyy-MM-dd"); a new day or month restarts that counter at 0 first. */
    fun record(u: UsageData, today: String): UsageData {
        val v = view(u, today)
        return UsageData(today, v.dayCount + 1, monthOf(today), v.monthCount + 1)
    }

    /** The counts as they stand on [today]: stale day/month counters read 0. */
    fun view(u: UsageData, today: String): UsageData {
        val month = monthOf(today)
        return UsageData(
            day = today,
            dayCount = if (u.day == today) u.dayCount else 0,
            month = month,
            monthCount = if (u.month == month) u.monthCount else 0,
        )
    }

    fun overLimit(u: UsageData, today: String, limit: Int): Boolean = view(u, today).monthCount >= limit
}
