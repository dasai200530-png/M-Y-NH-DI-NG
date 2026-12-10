package com.tetherlut.edit.session

import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ExifTimeTest {
    private val utc = ZoneId.of("UTC")

    @Test
    fun parsesWithOffset() {
        val expected = ZonedDateTime.of(2026, 12, 10, 14, 30, 5, 0, ZoneOffset.ofHours(7)).toInstant().toEpochMilli()
        assertEquals(expected, ExifTime.parse("2026:12:10 14:30:05", "+07:00", utc))
    }

    @Test
    fun usesZoneWithoutOffset() {
        val zone = ZoneId.of("Asia/Ho_Chi_Minh")
        val expected = ZonedDateTime.of(2026, 12, 10, 14, 30, 5, 0, zone).toInstant().toEpochMilli()
        assertEquals(expected, ExifTime.parse("2026:12:10 14:30:05", null, zone))
        assertEquals(expected, ExifTime.parse("2026:12:10 14:30:05", "", zone))
    }

    @Test
    fun invalidInputIsNull() {
        assertNull(ExifTime.parse("0000:00:00 00:00:00", null, utc))
        assertNull(ExifTime.parse("", null, utc))
        assertNull(ExifTime.parse(null, null, utc))
        assertNull(ExifTime.parse("rác", "+07:00", utc))
    }

    @Test
    fun captureTimePriority() {
        assertEquals(7L, ExifTime.captureTime(7L, 50L, 99L))
        assertEquals(50L, ExifTime.captureTime(null, 50L, 99L))
        assertEquals(99L, ExifTime.captureTime(null, 0L, 99L))
        assertEquals(99L, ExifTime.captureTime(null, null, 99L))
    }
}
