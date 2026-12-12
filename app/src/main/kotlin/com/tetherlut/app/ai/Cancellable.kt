package com.tetherlut.app.ai

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * Chạy [block] chặn trên IO; khi coroutine bị hủy thì gọi [onCancel] trên một luồng nền riêng (không bao giờ trên
 * luồng đang hủy, thường là Main: đóng HTTPS có thể làm I/O mạng) để làm [block] thoát ngay
 * (vd. `HttpURLConnection.disconnect()`). [block] nhận `isCancelled` để tự kiểm ngay trước khi kết nối/ghi, phòng khi
 * hủy rơi vào trước lúc `disconnect()` có tác dụng. Hủy luôn ném [CancellationException], không bao giờ nuốt.
 */
suspend fun <T> cancellableBlocking(onCancel: () -> Unit, block: (isCancelled: () -> Boolean) -> T): T = coroutineScope {
    val cancelled = java.util.concurrent.atomic.AtomicBoolean(false)
    val work = async(Dispatchers.IO) {
        try {
            block { cancelled.get() }
        } catch (e: Exception) {
            // Lỗi do chính việc ngắt kết nối không được thắng lệnh hủy.
            if (cancelled.get()) throw CancellationException("cancelled") else throw e
        }
    }
    try {
        work.await()
    } catch (e: CancellationException) {
        cancelled.set(true)
        // await() ném ngay khi bị hủy; việc chặn bên dưới thoát vì kết nối đã ngắt (làm ở luồng nền).
        kotlin.concurrent.thread(name = "cancel-blocking") { runCatching { onCancel() } }
        throw e
    }
}

/** Mã lượt chạy: chỉ lượt hiện hành mới được ghi trạng thái; [invalidate] khi hủy hoặc đổi ảnh. */
class RunToken {
    private val n = AtomicInteger(0)

    fun begin(): Int = n.incrementAndGet()

    fun invalidate() {
        n.incrementAndGet()
    }

    fun isCurrent(token: Int): Boolean = n.get() == token
}
