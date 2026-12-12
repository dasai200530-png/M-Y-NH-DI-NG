package com.tetherlut.app.ai

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * Chạy [block] chặn trên IO; khi coroutine bị hủy thì gọi [onCancel] (từ luồng khác) để làm [block] thoát ngay
 * (vd. `HttpURLConnection.disconnect()`). Hủy luôn ném [CancellationException], không bao giờ nuốt.
 */
suspend fun <T> cancellableBlocking(onCancel: () -> Unit, block: () -> T): T = coroutineScope {
    val cancelled = java.util.concurrent.atomic.AtomicBoolean(false)
    val work = async(Dispatchers.IO) {
        try {
            block()
        } catch (e: Exception) {
            // Lỗi do chính việc ngắt kết nối không được thắng lệnh hủy.
            if (cancelled.get()) throw CancellationException("cancelled") else throw e
        }
    }
    try {
        work.await()
    } catch (e: CancellationException) {
        cancelled.set(true)
        onCancel() // await() ném ngay khi bị hủy; việc chặn bên dưới thoát vì kết nối đã ngắt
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
