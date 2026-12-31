package com.tetherlut.edit.ai

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UsageCounterTest {
    @Test
    fun twoRecordsSameDay() {
        var u = UsageData()
        u = UsageCounter.record(u, "2026-12-12")
        u = UsageCounter.record(u, "2026-12-12")
        assertEquals(UsageData("2026-12-12", 2, "2026-12", 2), u)
    }

    @Test
    fun newDaySameMonthResetsDayOnly() {
        var u = UsageData()
        repeat(2) { u = UsageCounter.record(u, "2026-12-12") }
        u = UsageCounter.record(u, "2026-12-13")
        assertEquals(1, u.dayCount)
        assertEquals(3, u.monthCount)
        assertEquals("2026-12-13", u.day)
    }

    @Test
    fun newMonthResetsBoth() {
        var u = UsageData()
        repeat(3) { u = UsageCounter.record(u, "2026-12-12") }
        u = UsageCounter.record(u, "2027-01-01")
        assertEquals(UsageData("2027-01-01", 1, "2027-01", 1), u)
    }

    @Test
    fun viewShowsZeroForStalePeriods() {
        val u = UsageData("2026-12-12", 4, "2026-12", 9)
        assertEquals(u, UsageCounter.view(u, "2026-12-12"))
        val nextDay = UsageCounter.view(u, "2026-12-13")
        assertEquals(0, nextDay.dayCount)
        assertEquals(9, nextDay.monthCount)
        val nextMonth = UsageCounter.view(u, "2027-01-02")
        assertEquals(0, nextMonth.dayCount)
        assertEquals(0, nextMonth.monthCount)
    }

    @Test
    fun overLimitOnlyForCurrentMonth() {
        val u = UsageData("2026-12-12", 1, "2026-12", 5)
        assertFalse(UsageCounter.overLimit(u, "2026-12-12", 6))
        assertTrue(UsageCounter.overLimit(u, "2026-12-12", 5))
        assertTrue(UsageCounter.overLimit(u, "2026-12-30", 3))
        assertFalse(UsageCounter.overLimit(u, "2027-01-01", 1))
    }

    @Test
    fun aiConfigDefaultsAndClamping() {
        val c = AiConfig()
        assertEquals("gemini-3.6-flash", c.suggestModel)
        assertEquals("gemini-3.1-flash-lite-image", c.imageModel)
        assertEquals(100, c.monthlyLimit)
        val bad = AiConfig(suggestModel = "  ", imageModel = "", monthlyLimit = 0).sanitized()
        assertEquals("gemini-3.6-flash", bad.suggestModel)
        assertEquals("gemini-3.1-flash-lite-image", bad.imageModel)
        val legacy = AiConfig(suggestModel = "gemini-2.5-flash", imageModel = " gemini-2.5-flash-image ").sanitized()
        assertEquals("gemini-3.6-flash", legacy.suggestModel)
        assertEquals("gemini-3.1-flash-lite-image", legacy.imageModel)
        assertEquals(1, bad.monthlyLimit)
        assertEquals(10000, AiConfig(monthlyLimit = 999999).sanitized().monthlyLimit)
        assertEquals("x", AiConfig(suggestModel = " x ").sanitized().suggestModel)
    }

    @Test
    fun aiConfigAndUsageRoundTripJson() {
        val c = AiConfig("a", "b", 7)
        assertEquals(c, Json.decodeFromString<AiConfig>(Json.encodeToString(c)))
        val u = UsageData("2026-12-12", 1, "2026-12", 2)
        assertEquals(u, Json.decodeFromString<UsageData>(Json.encodeToString(u)))
    }
}
