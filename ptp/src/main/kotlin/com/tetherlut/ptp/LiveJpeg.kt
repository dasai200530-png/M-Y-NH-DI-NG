package com.tetherlut.ptp

/** Có một tệp JPEG bắt đầu ở [at] hay không. */
fun jpegAt(data: ByteArray, at: Int): Boolean =
    at >= 0 && at + 2 < data.size && data[at] == 0xFF.toByte() && data[at + 1] == 0xD8.toByte() && data[at + 2] == 0xFF.toByte()

/** Từ chỗ JPEG đầu tiên tới hết [data] (phần thừa sau ảnh không làm hỏng việc giải mã). null khi không có ảnh. */
fun firstJpeg(data: ByteArray): ByteArray? {
    val start = (0 until data.size - 2).firstOrNull { jpegAt(data, it) } ?: return null
    return if (start == 0) data else data.copyOfRange(start, data.size)
}
