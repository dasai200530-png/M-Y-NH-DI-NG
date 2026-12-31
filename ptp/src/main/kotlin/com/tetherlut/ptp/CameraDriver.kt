package com.tetherlut.ptp

data class CapturedImage(
    val fileName: String,
    val rawFileName: String?,
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
    val captureDate: String,
) {
    override fun equals(other: Any?): Boolean =
        other is CapturedImage && fileName == other.fileName && rawFileName == other.rawFileName &&
            bytes.contentEquals(other.bytes) && width == other.width && height == other.height &&
            captureDate == other.captureDate

    override fun hashCode(): Int = fileName.hashCode() * 31 + bytes.contentHashCode()

    override fun toString(): String = "CapturedImage($fileName, raw=$rawFileName, ${bytes.size} bytes, ${width}x$height)"
}

/** Lỗi do cài đặt máy ảnh; [hintVi] là câu hướng dẫn tiếng Việt cho người dùng. */
class CameraSetupException(val hintVi: String, cause: Throwable? = null) : Exception(hintVi, cause)

interface CameraDriver {
    val brand: String

    /** null khi hãng này chưa điều khiển từ xa được. */
    val remote: RemoteControl? get() = null
    fun connect()
    fun pendingImages(): Int
    fun downloadNext(onProgress: (Long, Long) -> Unit): CapturedImage
    fun waitForActivity(timeoutMs: Int)
    fun disconnect()
}
