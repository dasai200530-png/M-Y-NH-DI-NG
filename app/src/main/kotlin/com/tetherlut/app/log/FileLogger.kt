package com.tetherlut.app.log

import com.tetherlut.ptp.PtpLogger
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Ghi log ra file, mỗi dòng có `HH:mm:ss.SSS`. Quá [maxBytes] thì xoay vòng sang `log.1`. An toàn đa luồng. */
class FileLogger(
    private val file: File,
    private val maxBytes: Long = 5L * 1024 * 1024,
) : PtpLogger {
    private val lock = Any()
    private val format = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    override fun log(line: String) {
        synchronized(lock) {
            try {
                file.parentFile?.mkdirs()
                val bytes = (format.format(Date()) + " " + line + "\n").toByteArray(Charsets.UTF_8)
                if (file.length() + bytes.size > maxBytes) rotate()
                file.appendBytes(bytes)
            } catch (_: Exception) {
                // log không bao giờ được làm hỏng luồng chính
            }
        }
    }

    private fun rotate() {
        val old = File(file.parentFile, "log.1")
        old.delete()
        file.renameTo(old)
    }
}
