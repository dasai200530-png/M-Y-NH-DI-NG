package com.tetherlut.edit.session

import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.video.VideoStyle
import kotlinx.serialization.Serializable

@Serializable
enum class PhotoSource { CAMERA, LIBRARY }

/** Lọc nhanh: Giữ hay Bỏ (null = chưa xét). Ảnh Bỏ không bao giờ hiện cho khách. */
@Serializable
enum class Cull { KEEP, REJECT }

@Serializable
data class SavedInfo(val uri: String, val renderKey: String, val savedAtMs: Long)

@Serializable
data class Photo(
    val id: String,
    /** Relative to the session directory. */
    val file: String,
    val displayName: String,
    val source: PhotoSource,
    val captureTimeMs: Long,
    val addedAtMs: Long,
    val rawFileName: String? = null,
    val layer: EditLayer = EditLayer(),
    val history: EditHistory = EditHistory(),
    val saved: SavedInfo? = null,
    val cull: Cull? = null,
)

@Serializable
data class Scene(
    val id: String,
    val name: String,
    val layer: EditLayer = EditLayer(),
    val photoIds: List<String>,
)

@Serializable
data class Session(
    val id: String,
    val name: String,
    val createdAtMs: Long,
    val recipeName: String? = null,
    val recipeLayer: EditLayer = EditLayer(),
    val scenes: List<Scene> = emptyList(),
    val photos: Map<String, Photo> = emptyMap(),
    val collages: List<Collage> = emptyList(),
    val videos: List<VideoClip> = emptyList(),
    /** Ảnh mới về nhận chỉnh kiểu nào (xem [NextPhoto]); null = buổi cũ, chưa chọn lần nào. */
    val nextMode: NextMode? = null,
    /** Ảnh làm mẫu cho [NextMode.LIKE_PHOTO]; null = ảnh mới nhất. */
    val nextFrom: String? = null,
    /** Màu của [nextCombo]. */
    val nextLut: LutRef? = null,
    /** Khóa "ảnh sau" (xem [NextPhoto.toggleLock]). Tên cũ giữ lại để đọc được buổi đã lưu. */
    val lutLocked: Boolean = false,
    /** Chỉnh cố định cho ảnh sau: combo đã chọn, hoặc bản chép của ảnh mẫu khi đang khóa. LUT nằm ở [nextLut]. */
    val nextCombo: EditLayer? = null,
    val nextComboName: String? = null,
    /** SĐT / Zalo của khách để gửi lại ảnh; chỉ lưu trong máy, không ghi nhật ký. */
    val clientPhone: String? = null,
)

/** Video ngắn 9:16 đã dựng và lưu vào thư viện; khóa Drive là `v:<id>`. */
@Serializable
data class VideoClip(
    val id: String,
    val createdAtMs: Long,
    val fileName: String,
    val durationMs: Int,
    val style: VideoStyle,
    val itemKeys: List<String>,
    val withMusic: Boolean,
    val withLogo: Boolean,
    val saved: SavedInfo,
    /** Tên mẫu video đã dùng; null = kiểu tự động [style]. */
    val templateName: String? = null,
)

/** Một ô của ảnh ghép: ảnh [photoId] với độ phóng [zoom] (1..5) và dịch [panX]/[panY] (−1..1). */
@Serializable
data class CollageSlot(val photoId: String, val zoom: Float = 1f, val panX: Float = 0f, val panY: Float = 0f)

@Serializable
data class Collage(
    val id: String,
    val templateId: String,
    val slots: Map<Int, CollageSlot> = emptyMap(),
    /** Chữ đã sửa, theo `TemplateText.id`. */
    val texts: Map<String, String> = emptyMap(),
    val createdAtMs: Long,
    val saved: SavedInfo? = null,
)

enum class EditTarget { SESSION, SCENE, PHOTO }
