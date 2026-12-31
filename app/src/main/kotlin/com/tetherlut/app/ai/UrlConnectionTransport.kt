package com.tetherlut.app.ai

import com.tetherlut.edit.ai.HttpResponse
import com.tetherlut.edit.ai.HttpTransport
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException

/**
 * POST bằng HttpURLConnection. Không thử lại, không log thân/tiêu đề yêu cầu (có ảnh và khóa API).
 * Lỗi mạng ném IOException cho GeminiClient. Hủy coroutine = ngắt kết nối ngay (xem [cancellableBlocking]).
 */
class UrlConnectionTransport : HttpTransport {
    override suspend fun post(url: String, headers: Map<String, String>, body: String, timeoutMs: Int): HttpResponse {
        val conn = URL(url).openConnection() as HttpURLConnection
        return cancellableBlocking(onCancel = { conn.disconnect() }) { isCancelled ->
            try {
                if (isCancelled()) throw CancellationException("cancelled")
                conn.requestMethod = "POST"
                conn.connectTimeout = CONNECT_TIMEOUT_MS
                conn.readTimeout = timeoutMs
                conn.doOutput = true
                headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
                if (isCancelled()) throw CancellationException("cancelled") // hủy rơi trước lúc kết nối
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val stream = if (code >= 400) conn.errorStream else conn.inputStream
                val text = stream?.use { String(it.readBytes(), Charsets.UTF_8) }.orEmpty()
                HttpResponse(code, text)
            } finally {
                conn.disconnect()
            }
        }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
    }
}
