package com.tetherlut.edit

import java.io.File
import java.io.FileOutputStream

/** Ghi tệp an toàn: ghi vào `.part`, fsync, rồi đổi tên đè lên đích. */
object AtomicFiles {
    fun write(target: File, bytes: ByteArray) {
        target.absoluteFile.parentFile?.mkdirs()
        val part = File(target.absolutePath + ".part")
        try {
            FileOutputStream(part).use { out ->
                out.write(bytes)
                out.flush()
                out.fd.sync()
            }
            java.nio.file.Files.move(
                part.toPath(),
                target.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            )
        } finally {
            if (part.exists()) part.delete()
        }
    }

    fun writeText(target: File, text: String) = write(target, text.toByteArray(Charsets.UTF_8))
}
