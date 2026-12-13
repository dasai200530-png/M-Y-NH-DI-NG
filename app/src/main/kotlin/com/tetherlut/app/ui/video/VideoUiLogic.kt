package com.tetherlut.app.ui.video

import com.tetherlut.edit.video.VideoDuration
import com.tetherlut.edit.video.VideoSpec

/** Phần thuần của màn Video ngắn (kiểm thử được không cần Android). */
object VideoUiLogic {
    fun createDisabledReason(
        selected: Int,
        running: Boolean,
        musicLoading: Boolean,
        selfChecking: Boolean = false,
    ): String? = when {
        selfChecking -> "Đang kiểm tra dựng video"
        running -> "Đang dựng một video khác"
        musicLoading -> "Đang đọc file nhạc…"
        else -> VideoDuration.countProblem(selected)
    }

    /** Thêm/bỏ [key] giữ thứ tự chọn; quá tối đa thì trả danh sách cũ kèm thông báo. */
    fun toggle(selection: List<String>, key: String): Pair<List<String>, String?> = when {
        key in selection -> selection.filter { it != key } to null
        selection.size >= VideoSpec.MAX_ITEMS -> selection to "Chọn tối đa ${VideoSpec.MAX_ITEMS} ảnh"
        else -> (selection + key) to null
    }

    fun timeLabel(ms: Long): String {
        val total = (ms.coerceAtLeast(0) / 1000).toInt()
        return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
    }

    fun maxMusicStartMs(durationMs: Long): Long = maxOf(0L, durationMs - 5000L)

    /** (bật được, đang bật). */
    fun logoSwitch(hasLogoFile: Boolean, onSave: Boolean): Pair<Boolean, Boolean> =
        hasLogoFile to (hasLogoFile && onSave)
}
