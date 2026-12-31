package com.tetherlut.app.video

import com.tetherlut.edit.music.BeatGrid
import com.tetherlut.edit.session.VideoClip
import com.tetherlut.edit.video.VideoStyle
import java.io.File

/** Nhạc đã chọn: tệp đã sao chép vào cache, tên hiển thị, độ dài và điểm bắt đầu (micro giây). */
data class MusicChoice(val file: File, val displayName: String, val durationUs: Long, val startUs: Long)

data class VideoRequest(
    val sessionId: String,
    val keys: List<String>,
    val style: VideoStyle,
    val totalMs: Int,
    val music: MusicChoice?,
    val withLogo: Boolean,
    /** Mẫu video đã chọn; null = kiểu tự động [style]/[totalMs]. Khi có mẫu, [totalMs] chỉ là ước lượng để kiểm tra chỗ trống. */
    val templateId: String? = null,
    /** Chữ người dùng đổi cho lần dựng này (thứ tự ô → chữ), không ghi vào mẫu. */
    val texts: Map<Int, String> = emptyMap(),
    /** Bài nhạc có sẵn trong app; dùng khi [music] = null. */
    val track: String? = null,
    /** Không dùng nhạc nào, kể cả nhạc đi kèm mẫu. */
    val silent: Boolean = false,
    /** Cắt ảnh theo lưới phách này (tính từ đầu file nhạc); null = giữ đúng độ dài ô của mẫu. */
    val beat: BeatGrid? = null,
)

sealed interface VideoProgress {
    data class Preparing(val done: Int, val total: Int) : VideoProgress
    data class Encoding(val fraction: Float, /** Không có bước chuẩn bị ảnh: phần trăm tính từ 0. */ val wholeJob: Boolean = false) : VideoProgress
    data object Saving : VideoProgress
}

sealed interface VideoState {
    data object Idle : VideoState
    data class Running(val progress: VideoProgress) : VideoState
    data class Done(val sessionId: String, val clip: VideoClip, val skipped: Int) : VideoState
    data class Failed(val messageVi: String) : VideoState
    data object Cancelled : VideoState
}
