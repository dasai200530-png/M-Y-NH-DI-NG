package com.tetherlut.ptp

import java.io.File

/** Ghi ảnh ra bộ nhớ; chỉ trả về sau khi file đã được ghi xong. */
fun interface ImageSink {
    fun save(image: CapturedImage): File
}
