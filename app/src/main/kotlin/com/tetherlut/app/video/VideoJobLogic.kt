package com.tetherlut.app.video

import com.tetherlut.edit.video.VideoSpec

object VideoJobLogic {
    private const val MARGIN_BYTES = 50_000_000L

    /** Cần 2 × dung lượng ước tính + 50 MB trống (tệp tạm + bản trong thư viện). */
    fun spaceProblem(usableBytes: Long, totalMs: Int): String? =
        if (usableBytes < 2 * VideoSpec.estimatedBytes(totalMs) + MARGIN_BYTES) {
            "Bộ nhớ trống không đủ để dựng video"
        } else {
            null
        }

    fun afterPrepare(total: Int, failed: Int): String? {
        val ok = total - failed
        return if (ok < VideoSpec.MIN_ITEMS) "Chỉ dựng được $ok ảnh, cần ít nhất ${VideoSpec.MIN_ITEMS}" else null
    }
}
