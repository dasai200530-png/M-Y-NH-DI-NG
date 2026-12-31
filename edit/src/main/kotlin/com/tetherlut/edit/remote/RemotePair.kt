package com.tetherlut.edit.remote

import com.tetherlut.edit.tablet.LanAddress
import java.security.SecureRandom

/** Mã ghép hai điện thoại: 8 ký tự dễ đọc (không có 0/O, 1/I/L), hiện dạng `ABCD-EFGH`. */
object RemoteCode {
    const val LENGTH = 8
    private const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"

    fun create(random: SecureRandom = SecureRandom()): String =
        String(CharArray(LENGTH) { ALPHABET[random.nextInt(ALPHABET.length)] })

    fun pretty(code: String): String = code.chunked(4).joinToString("-")

    /** Chữ người dùng gõ → mã, bỏ khoảng trắng và gạch nối; null khi chưa đủ hoặc có ký tự lạ. */
    fun normalize(text: String): String? =
        text.uppercase().filterNot { it.isWhitespace() || it == '-' }.takeIf { c -> c.length == LENGTH && c.all { it in ALPHABET } }
}

/** Nơi máy chụp đang chờ và mã để vào. [toString] không in mã, để lỡ ghi log cũng không lộ. */
data class RemotePair(val host: String, val port: Int, val code: String) {
    override fun toString() = "RemotePair($host:$port)"

    fun qrText(): String = "$PREFIX?h=$host&p=$port&c=$code"

    companion object {
        private const val PREFIX = "TETHERLUT-REMOTE:1"
        val PORTS = 8790..8799

        /** Đọc nội dung QR; null khi không phải mã ghép của app. Chỉ nhận địa chỉ mạng nội bộ. */
        fun parse(text: String): RemotePair? {
            val (head, query) = text.trim().split('?', limit = 2).takeIf { it.size == 2 } ?: return null
            if (head != PREFIX) return null
            val q = query.split('&').mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
            return of(q["h"] ?: return null, q["p"] ?: return null, q["c"] ?: return null)
        }

        /** Gõ tay: địa chỉ dạng `192.168.43.1` hoặc `192.168.43.1:8791`, và mã. */
        fun typed(address: String, code: String): RemotePair? {
            val parts = address.trim().removePrefix("http://").trimEnd('/').split(':')
            return of(parts[0], parts.getOrNull(1) ?: PORTS.first.toString(), code).takeIf { parts.size <= 2 }
        }

        private fun of(host: String, port: String, code: String): RemotePair? {
            if (!LanAddress.isPrivate(host)) return null
            val p = port.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            return RemotePair(host, p, RemoteCode.normalize(code) ?: return null)
        }
    }
}
