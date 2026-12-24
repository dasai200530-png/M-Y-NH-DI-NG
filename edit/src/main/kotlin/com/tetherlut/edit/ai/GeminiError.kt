package com.tetherlut.edit.ai

/**
 * Every failure of a Gemini call. Messages are fixed Vietnamese text: they never carry the API key,
 * request bodies or headers.
 */
sealed class GeminiError(val messageVi: String) : Exception(messageVi) {
    class InvalidKey : GeminiError("Khóa API không hợp lệ hoặc không có quyền")

    /** [needsBilling]: Google báo hạn mức 0, tức model này không có gói miễn phí. */
    class Quota(val needsBilling: Boolean = false) : GeminiError(
        if (needsBilling) "Model này không có gói miễn phí: bật thanh toán trong Google AI Studio hoặc đổi model"
        else "Đã hết hạn mức Gemini – thử lại sau",
    )

    class ModelUnavailable(val model: String) :
        GeminiError("Khóa này không dùng được model \"$model\" – vào Cài đặt → AI, xóa ô model để dùng model mặc định")

    class Blocked(val reason: String) : GeminiError("Gemini từ chối xử lý ảnh này ($reason)")

    class Server(val code: Int) : GeminiError("Máy chủ Gemini lỗi ($code)")

    class Network : GeminiError("Không kết nối được Gemini – kiểm tra mạng")

    /** [detail] is for debugging only; callers must never put request bodies or headers in it. */
    class BadResponse(val detail: String = "") : GeminiError("Phản hồi Gemini không đọc được")
}
