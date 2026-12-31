package com.tetherlut.edit.film

import com.tetherlut.edit.EditLayer
import kotlin.math.roundToLong
import kotlinx.serialization.Serializable

/** Khung của video thành phẩm (điểm ảnh). */
@Serializable
enum class FilmFrame(val labelVi: String, val useVi: String, val w: Int, val h: Int) {
    TALL("9:16", "TikTok, Reels, Story", 1080, 1920),
    FEED("4:5", "Bảng tin Facebook, Instagram", 1080, 1350),
    SQUARE("1:1", "Vuông", 1080, 1080),
    WIDE("16:9", "YouTube, xem trên TV", 1920, 1080),
}

/** Cách đặt clip khác tỉ lệ vào khung. */
@Serializable
enum class FilmFit(val labelVi: String) {
    FILL("Đầy khung"),
    BLUR("Nền mờ"),
}

/**
 * Một đoạn clip trong phim: trỏ tới tệp gốc ([uri], không sao chép) và phần được dùng [inMs]..[outMs] của tệp đó.
 * [width]/[height] là cỡ khi nhìn đúng chiều. [focusX]/[focusY] (0..1) = phần giữ lại khi khung cắt bớt clip.
 */
@Serializable
data class FilmClip(
    val id: String,
    val uri: String,
    val name: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val hasAudio: Boolean,
    val hdr: Boolean = false,
    val fps: Float? = null,
    val inMs: Long = 0,
    val outMs: Long = durationMs,
    val speed: Float = 1f,
    val muted: Boolean = false,
    val focusX: Float = 0.5f,
    val focusY: Float = 0.5f,
) {
    /** Độ dài phần được dùng, tính trên tệp gốc. */
    val cutMs: Long get() = outMs - inMs

    /** Độ dài khi phát (đã tính tốc độ). */
    val playMs: Long get() = (cutMs / speed.toDouble()).roundToLong()

    /** Tiếng gốc có vào phim: đổi tốc độ thì bỏ tiếng, vì tiếng nhanh/chậm nghe méo. */
    val audible: Boolean get() = hasAudio && !muted && speed == 1f
}

/** Nhạc nền: bài có sẵn ([track]) hoặc tệp người dùng nạp ([file], tên tệp trong thư mục phim). */
@Serializable
data class FilmMusic(
    val track: String? = null,
    val file: String? = null,
    val name: String? = null,
    val fileMs: Long = 0,
    val startMs: Long = 0,
    val volume: Float = 0.6f,
)

/** Một phim đang dựng của Buổi. [look] chỉ dùng LUT và các thanh chỉnh chung (xem [FilmLook]). */
@Serializable
data class FilmProject(
    val clips: List<FilmClip> = emptyList(),
    val look: EditLayer = EditLayer(),
    val frame: FilmFrame = FilmFrame.TALL,
    val fit: FilmFit = FilmFit.FILL,
    val music: FilmMusic? = null,
    val clipVolume: Float = 1f,
    val withLogo: Boolean = false,
) {
    val totalMs: Long get() = clips.sumOf { it.playMs }
}
