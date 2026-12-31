package com.tetherlut.ptp

/** Tình trạng máy ảnh đọc được trong lúc điều khiển từ xa. */
data class CameraLook(
    /** null khi máy ảnh không báo đang quay hay không. */
    val recording: Boolean? = null,
    /** Bánh xe chế độ đang ở Movie hoặc S&Q: không chụp ảnh được. */
    val movieDial: Boolean = false,
    /** Ảnh chỉ ghi vào thẻ, không gửi qua cáp. */
    val cardOnly: Boolean = false,
    /** Pin máy ảnh, phần trăm. */
    val battery: Int? = null,
    /** Lý do máy ảnh báo là không mở được khung hình hay không quay được, tiếng Việt. */
    val problemVi: String? = null,
)

/**
 * Bấm máy và xem khung hình qua cáp. Hãng nào làm được thì driver trả về ở [CameraDriver.remote].
 * Mọi hàm chặn và chỉ gọi từ vòng lặp của [CameraController] (phiên PTP không an toàn đa luồng).
 */
interface RemoteControl {
    /** Tình trạng ở lần hỏi máy ảnh gần nhất. */
    val look: CameraLook

    fun begin()

    fun end()

    /** Một khung hình JPEG; null khi máy ảnh chưa có khung mới. */
    fun liveFrame(): ByteArray?

    /**
     * Bấm nút chụp một lần: lấy nét rồi chụp. Ảnh tới sau bằng đường nhận ảnh thường.
     * false khi không lấy được nét: tùy cài đặt, máy ảnh có thể đã không chụp.
     */
    fun shoot(): Boolean

    /** Bấm nửa nút để lấy nét ở vùng nét đang đặt trên máy ảnh. */
    fun focus()

    /** Bắt đầu hoặc dừng quay vào thẻ. false khi máy ảnh báo là không làm theo. */
    fun record(on: Boolean): Boolean
}

/** Gọi trên luồng của vòng lặp máy ảnh. */
interface RemoteListener {
    fun onFrame(jpeg: ByteArray)

    fun onLook(look: CameraLook)

    /** Máy ảnh này chưa điều khiển từ xa được. */
    fun onUnsupported(brand: String)
}
