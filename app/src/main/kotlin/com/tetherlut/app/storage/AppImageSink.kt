package com.tetherlut.app.storage

import com.tetherlut.ptp.CapturedImage
import com.tetherlut.ptp.ImageSink
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Ghi ảnh vào `dir/<yyyyMMdd>/<fileName>` qua file `.part` rồi đổi tên; trùng tên thì thêm `_1`, `_2`... */
class AppImageSink(private val dir: File) : ImageSink {

    @Synchronized
    override fun save(image: CapturedImage): File {
        val folder = File(dir, dayFolder(image.captureDate))
        if (!folder.isDirectory && !folder.mkdirs() && !folder.isDirectory) {
            throw java.io.IOException("Không tạo được thư mục ${folder.path}")
        }
        val safeName = File(image.fileName.replace('\\', '/')).name.ifBlank { "image.jpg" }
        val target = uniqueFile(folder, safeName)
        val part = File(folder, target.name + ".part")
        try {
            FileOutputStream(part).use { out ->
                out.write(image.bytes)
                out.flush()
                out.fd.sync()
            }
            if (!part.renameTo(target)) throw java.io.IOException("Không đổi tên được ${part.path}")
        } catch (e: Exception) {
            part.delete()
            throw e
        }
        return target
    }

    private fun uniqueFile(folder: File, name: String): File {
        var candidate = File(folder, name)
        if (!candidate.exists()) return candidate
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (true) {
            candidate = File(folder, "${base}_$i$ext")
            if (!candidate.exists()) return candidate
            i++
        }
    }

    /** captureDate của PTP có dạng `yyyyMMdd'T'HHmmss`; nếu hỏng thì dùng ngày hôm nay. */
    private fun dayFolder(captureDate: String): String {
        val head = captureDate.take(8)
        return if (head.length == 8 && head.all { it.isDigit() }) head
        else SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
    }
}
