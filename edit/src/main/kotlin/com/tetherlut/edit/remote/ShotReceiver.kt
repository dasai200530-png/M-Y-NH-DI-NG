package com.tetherlut.edit.remote

import java.io.File
import java.io.IOException
import java.io.OutputStream

/**
 * Ghép các mảnh tệp nhận từ máy chụp thành một tệp tạm trong [dir]. Chỉ trả tệp khi nhận đủ đúng số byte đã báo, nên không
 * bao giờ đưa ảnh cụt vào buổi. [abort] gọi được từ luồng khác (lúc mất kết nối).
 */
class ShotReceiver(private val dir: File) {
    private var out: OutputStream? = null
    private var file: File? = null
    private var got = 0L

    var shotId: String? = null
        private set
    var expected: Long = 0
        private set

    /** Phần đã nhận, 0..1. */
    val progress: Float get() = if (expected <= 0) 0f else (got.toDouble() / expected).toFloat().coerceIn(0f, 1f)

    @Synchronized
    fun start(shotId: String, bytes: Long) {
        abort()
        if (bytes < 0) throw IOException("Kích thước tệp sai")
        if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) throw IOException("Không tạo được thư mục tạm")
        // Tên do máy này đặt: không dùng chữ nào từ máy kia làm đường dẫn.
        val f = File.createTempFile("shot", ".part", dir)
        this.shotId = shotId
        expected = bytes
        got = 0
        file = f
        out = f.outputStream().buffered()
    }

    @Synchronized
    fun chunk(bytes: ByteArray) {
        val o = out ?: return
        got += bytes.size
        if (got > expected) {
            abort()
            throw IOException("Tệp dài hơn đã báo")
        }
        try {
            o.write(bytes)
        } catch (e: IOException) {
            abort()
            throw e
        }
    }

    /** Tệp hoàn chỉnh (người gọi lo xóa), hoặc null khi thiếu dữ liệu hay máy kia báo lỗi. */
    @Synchronized
    fun end(ok: Boolean): File? {
        val f = file
        val whole = ok && out != null && got == expected
        try {
            out?.close()
        } catch (e: IOException) {
            abort()
            throw e
        }
        out = null
        if (f == null || !whole) {
            abort()
            return null
        }
        file = null
        shotId = null
        return f
    }

    @Synchronized
    fun abort() {
        try {
            out?.close()
        } catch (_: IOException) {
            // đang bỏ tệp này
        }
        out = null
        file?.delete()
        file = null
        shotId = null
        got = 0
        expected = 0
    }
}
