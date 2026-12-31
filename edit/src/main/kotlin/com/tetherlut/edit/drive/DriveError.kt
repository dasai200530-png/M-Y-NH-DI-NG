package com.tetherlut.edit.drive

/**
 * Failures of the Drive REST core. Messages are Vietnamese and never contain a token or a URL.
 * [retryable] errors are worth retrying later; the others stop the item (or the whole queue).
 */
sealed class DriveError(val messageVi: String, val retryable: Boolean) : Exception(messageVi) {
    /** Token missing/expired and a silent refresh did not help: the user must sign in again. */
    class NeedsSignIn : DriveError("Cần đăng nhập lại Google Drive.", false)

    class Network : DriveError("Không có kết nối mạng.", true)

    class RateLimited : DriveError("Google Drive đang giới hạn tốc độ, sẽ thử lại sau.", true)

    class QuotaFull : DriveError("Google Drive đã hết dung lượng.", false)

    class NotFound : DriveError("Không tìm thấy tệp trên Google Drive.", false)

    class Server : DriveError("Máy chủ Google Drive đang gặp sự cố, sẽ thử lại sau.", true)

    class BadResponse : DriveError("Google Drive trả về dữ liệu không hợp lệ.", false)

    class Rejected(val code: Int) : DriveError("Google Drive từ chối yêu cầu (mã $code).", false)
}
