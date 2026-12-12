package com.tetherlut.edit.ai

/**
 * Every failure of a Gemini call. Messages are fixed Vietnamese text: they never carry the API key,
 * request bodies or headers.
 */
sealed class GeminiError(val messageVi: String) : Exception(messageVi) {
    class InvalidKey : GeminiError("Khóa API không hợp lệ hoặc không có quyền")

    class Quota : GeminiError("Đã hết hạn mức Gemini – thử lại sau")

    class Blocked(val reason: String) : GeminiError("Gemini từ chối xử lý ảnh này ($reason)")

    class Server(val code: Int) : GeminiError("Máy chủ Gemini lỗi ($code)")

    class Network : GeminiError("Không kết nối được Gemini – kiểm tra mạng")

    /** [detail] is for debugging only; callers must never put request bodies or headers in it. */
    class BadResponse(val detail: String = "") : GeminiError("Phản hồi Gemini không đọc được")
}
