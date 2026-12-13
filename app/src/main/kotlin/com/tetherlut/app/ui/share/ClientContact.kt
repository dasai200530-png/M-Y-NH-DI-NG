package com.tetherlut.app.ui.share

/**
 * Số điện thoại / Zalo của khách, lưu trong buổi để gửi lại ảnh sau.
 * Chỉ nằm trong máy; không bao giờ ghi vào nhật ký.
 */
object ClientContact {

    /** Bỏ dấu cách, chấm, gạch; giữ dấu + ở đầu. Trả null nếu không giống số điện thoại (8–15 chữ số). */
    fun normalize(input: String): String? {
        val trimmed = input.trim()
        val plus = trimmed.startsWith("+")
        val digits = trimmed.filter { it.isDigit() }
        if (digits.length !in 8..15) return null
        if (trimmed.any { !it.isDigit() && it !in " .-()+" }) return null
        return if (plus) "+$digits" else digits
    }

    /** Dạng trong nước cho Zalo: +84… → 0…. */
    fun local(phone: String): String =
        if (phone.startsWith("+84")) "0" + phone.removePrefix("+84") else phone

    /** Hiện cho dễ đọc: 0912 345 678. */
    fun pretty(phone: String): String {
        val p = local(phone)
        if (p.startsWith("+") || p.length != 10) return p
        return "${p.substring(0, 4)} ${p.substring(4, 7)} ${p.substring(7)}"
    }

    /** Mở khung chat Zalo với số này. */
    fun zaloChatLink(phone: String): String = "https://zalo.me/${local(phone)}"

    /** Địa chỉ mở ứng dụng tin nhắn tới số này. */
    fun smsUri(phone: String): String = "smsto:$phone"
}
