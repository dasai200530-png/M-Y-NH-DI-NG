package com.tetherlut.app.video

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
)

sealed interface VideoProgress {
    data class Preparing(val done: Int, val total: Int) : VideoProgress
    data class Encoding(val fraction: Float) : VideoProgress
    data object Saving : VideoProgress
}

sealed interface VideoState {
    data object Idle : VideoState
    data class Running(val progress: VideoProgress) : VideoState
    data class Done(val sessionId: String, val clip: VideoClip, val skipped: Int) : VideoState
    data class Failed(val messageVi: String) : VideoState
    data object Cancelled : VideoState
}
