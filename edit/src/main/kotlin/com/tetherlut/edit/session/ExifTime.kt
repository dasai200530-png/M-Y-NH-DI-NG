package com.tetherlut.edit.session

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

object ExifTime {
    private val FORMAT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("uuuu:MM:dd HH:mm:ss").withResolverStyle(ResolverStyle.STRICT)

    /** EXIF DateTimeOriginal (+ optional OffsetTimeOriginal) to epoch ms; null when missing or invalid. */
    fun parse(dateTimeOriginal: String?, offset: String?, zone: ZoneId): Long? {
        val text = dateTimeOriginal?.trim().orEmpty()
        if (text.isEmpty()) return null
        val local = try {
            LocalDateTime.parse(text, FORMAT)
        } catch (_: Exception) {
            return null
        }
        val off = offset?.trim()?.takeIf { it.isNotEmpty() }?.let {
            try {
                ZoneOffset.of(it)
            } catch (_: Exception) {
                null
            }
        }
        return (if (off != null) local.toInstant(off) else local.atZone(zone).toInstant()).toEpochMilli()
    }

    /** Capture time priority: EXIF, then file modified time (when > 0), then the time the photo was added. */
    fun captureTime(exifMs: Long?, fileModifiedMs: Long?, addedAtMs: Long): Long =
        exifMs ?: fileModifiedMs?.takeIf { it > 0 } ?: addedAtMs
}
