package com.tetherlut.app.drive

import com.tetherlut.app.ai.cancellableBlocking
import com.tetherlut.edit.drive.DriveRequest
import com.tetherlut.edit.drive.DriveResponse
import com.tetherlut.edit.drive.DriveTransport
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException

/**
 * HTTP thật cho Drive bằng HttpURLConnection. Thân yêu cầu (ảnh) được chép theo khối 64 KB từ luồng
 * (`setFixedLengthStreamingMode`, không đệm cả file vào bộ nhớ). Không ghi log tiêu đề/URL (có token).
 * Lỗi mạng ném [IOException]. Hủy coroutine = ngắt kết nối (xem [cancellableBlocking]).
 *
 * HttpURLConnection không có PATCH: gửi `POST` kèm `X-HTTP-Method-Override: PATCH` (API Google chấp nhận).
 */
class UrlConnectionDriveTransport : DriveTransport {
    override suspend fun execute(req: DriveRequest, timeoutMs: Int): DriveResponse {
        // Token đi trong header: chỉ gửi qua HTTPS (kể cả URL Location do máy chủ trả về).
        if (!req.url.startsWith("https://", ignoreCase = true)) throw IOException("non-https url")
        val conn = URL(req.url).openConnection() as HttpURLConnection
        return cancellableBlocking(onCancel = { conn.disconnect() }) { isCancelled ->
            try {
                if (isCancelled()) throw CancellationException("cancelled")
                if (req.method == "PATCH") {
                    conn.requestMethod = "POST"
                    conn.setRequestProperty("X-HTTP-Method-Override", "PATCH")
                } else {
                    conn.requestMethod = req.method
                }
                conn.connectTimeout = CONNECT_TIMEOUT_MS
                conn.readTimeout = timeoutMs
                conn.instanceFollowRedirects = false
                req.headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
                val body = req.body
                if (body != null) {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", body.contentType)
                    conn.setFixedLengthStreamingMode(body.length)
                    if (isCancelled()) throw CancellationException("cancelled")
                    body.open().use { input ->
                        conn.outputStream.use { out ->
                            val buf = ByteArray(CHUNK)
                            while (true) {
                                if (isCancelled()) throw CancellationException("cancelled")
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                            }
                        }
                    }
                }
                val code = conn.responseCode
                val stream = if (code >= 400) conn.errorStream else conn.inputStream
                val text = stream?.use { String(it.readBytes(), Charsets.UTF_8) }.orEmpty()
                val headers = HashMap<String, String>()
                for ((k, v) in conn.headerFields) {
                    if (k != null && v.isNotEmpty()) headers[k] = v.first()
                }
                DriveResponse(code, headers, text)
            } finally {
                conn.disconnect()
            }
        }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
        const val CHUNK = 64 * 1024
    }
}
