package com.tetherlut.edit.video.template

import com.tetherlut.edit.video.Motion
import com.tetherlut.edit.video.NormRect
import com.tetherlut.edit.video.Transition
import kotlinx.serialization.Serializable

/** Chuyển động của ảnh trong một ô (Ken Burns). */
@Serializable
enum class SlotMotion(val labelVi: String, val motion: Motion) {
    ZOOM_IN("Phóng vào", Motion(1.00f, 1.12f, 0.5f, 0.5f, 0.5f, 0.5f)),
    ZOOM_OUT("Thu ra", Motion(1.12f, 1.00f, 0.5f, 0.5f, 0.5f, 0.5f)),
    PAN_LEFT("Lia trái", Motion(1.12f, 1.12f, 0.62f, 0.5f, 0.38f, 0.5f)),
    PAN_RIGHT("Lia phải", Motion(1.12f, 1.12f, 0.38f, 0.5f, 0.62f, 0.5f)),
    PAN_UP("Lia lên", Motion(1.12f, 1.12f, 0.5f, 0.62f, 0.5f, 0.38f)),
    PAN_DOWN("Lia xuống", Motion(1.12f, 1.12f, 0.5f, 0.38f, 0.5f, 0.62f)),
    STILL("Đứng yên", Motion(1.00f, 1.00f, 0.5f, 0.5f, 0.5f, 0.5f)),
}

@Serializable
enum class TextPos(val labelVi: String) { TOP("Trên"), CENTER("Giữa"), BOTTOM("Dưới") }

/** Cỡ chữ tính theo phần nghìn chiều rộng khung. */
@Serializable
enum class TextSize(val labelVi: String, val perMille: Int) { SMALL("Nhỏ", 50), MEDIUM("Vừa", 75), LARGE("Lớn", 110) }

/** Cách chữ hiện ra; chữ nào cũng mờ đi trước khi sang ảnh sau. */
@Serializable
enum class TextAnim(val labelVi: String) {
    NONE("Có sẵn"),
    FADE("Hiện dần"),
    RISE("Trượt lên"),
    POP("Nảy ra"),
    WIPE("Chạy ngang"),
}

@Serializable
enum class TextFont(val labelVi: String) { SANS("Đậm"), SERIF("Có chân"), CONDENSED("Hẹp"), MONO("Máy chữ") }

/** Khung vẽ sẵn trong app, phủ cả video. [window] là chỗ đặt ảnh (cùng tỉ lệ 9:16 nên ảnh không méo, không mất góc). */
@Serializable
enum class FrameStyle(val labelVi: String, val window: NormRect = NormRect(0f, 0f, 1f, 1f)) {
    NONE("Không khung"),
    WHITE("Viền trắng"),
    POLAROID("Polaroid", NormRect(0.08f, 0.04f, 0.92f, 0.88f)),
    FILM("Cuộn phim"),
    CINEMA("Điện ảnh"),
    GOLD("Viền vàng"),
    VHS("Băng VHS"),
    TET("Tết"),
    NOEL("Giáng sinh"),
    PARTY("Tiệc"),
}

@Serializable
enum class TemplateGroup(val labelVi: String) { SOFT("Nhẹ nhàng"), LIVELY("Sôi động"), EVENT("Dịp đặc biệt") }

/**
 * Một ô của mẫu: một ảnh của khách. [transition] = null theo mẫu chung.
 * [overlay] là tên file PNG trong thư mục mẫu, phủ lên ảnh của ô này (trượt/mờ cùng ảnh).
 */
@Serializable
data class TemplateSlot(
    val durationMs: Int = 2500,
    val motion: SlotMotion = SlotMotion.ZOOM_IN,
    val transition: Transition? = null,
    val text: String = "",
    val textPos: TextPos = TextPos.BOTTOM,
    val textSize: TextSize = TextSize.MEDIUM,
    val overlay: String? = null,
    val textAnim: TextAnim = TextAnim.NONE,
)

/**
 * Mẫu video 9:16 của riêng app. Các tên file ([music], [frame], [intro], [outro], overlay của ô)
 * nằm cùng thư mục với template.json; [frame] là PNG phủ cả video (khung viền), [intro]/[outro] là MP4 ngắn.
 * [frameStyle] là khung vẽ sẵn (nằm dưới [frame]); [track] là bài nhạc có sẵn trong app, chỉ dùng khi không có [music].
 */
@Serializable
data class VideoTemplate(
    val id: String,
    val name: String,
    val slots: List<TemplateSlot>,
    val transition: Transition = Transition.CROSSFADE,
    val transitionMs: Int = 600,
    val music: String? = null,
    val musicName: String? = null,
    val frame: String? = null,
    val intro: String? = null,
    val outro: String? = null,
    val frameStyle: FrameStyle = FrameStyle.NONE,
    val font: TextFont = TextFont.SANS,
    val track: String? = null,
    val group: TemplateGroup = TemplateGroup.SOFT,
    val version: Int = 1,
) {
    val builtIn: Boolean get() = id.startsWith(BUILT_IN_PREFIX)

    /** Tất cả tên file mà mẫu cần. */
    val assets: List<String>
        get() = listOfNotNull(music, frame, intro, outro) + slots.mapNotNull { it.overlay }

    companion object {
        const val BUILT_IN_PREFIX = "builtin-"
        const val FILE_NAME = "template.json"
    }
}
