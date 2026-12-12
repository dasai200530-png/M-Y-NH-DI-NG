package com.tetherlut.edit.template

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.serialization.Serializable

/** Hình chữ nhật theo điểm ảnh (dấu phẩy động). */
data class FloatRect(val x: Float, val y: Float, val w: Float, val h: Float)

/**
 * Mẫu ghép (JSON thuần). Tọa độ `x, y, w, h` của mọi phần tử là phần của [width]/[height] (chuẩn hóa 0..1).
 * Thứ tự vẽ: nền màu → [backgroundImage] (phủ kín) → hình `above=false` → ảnh trong ô → [overlays] → hình
 * `above=true` → chữ.
 */
@Serializable
data class Template(
    val format: Int = 1,
    val id: String,
    val name: String,
    val category: String = "Khác",
    val width: Int,
    val height: Int,
    val background: String = "#FFFFFF",
    val backgroundImage: String? = null,
    val cells: List<TemplateCell>,
    val overlays: List<TemplateImage> = emptyList(),
    val shapes: List<TemplateShape> = emptyList(),
    val texts: List<TemplateText> = emptyList(),
)

/** Ô ảnh. Nhiều ô cùng [slot] hiện cùng một ảnh. [radius] là phần của cạnh ngắn ô; [rotation] tính bằng độ. */
@Serializable
data class TemplateCell(
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val slot: Int,
    val radius: Float = 0f,
    val rotation: Float = 0f,
)

@Serializable
data class TemplateImage(val image: String, val x: Float, val y: Float, val w: Float, val h: Float)

/** [type] là `rect`, `oval` hoặc `line`; [stroke] = 0 là tô, > 0 là nét (phần của height). */
@Serializable
data class TemplateShape(
    val type: String,
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val color: String,
    val stroke: Float = 0f,
    val radius: Float = 0f,
    val above: Boolean = true,
)

/** [size] là phần của height; [align] `left|center|right`; [font] `sans|serif|script|mono`. */
@Serializable
data class TemplateText(
    val id: String,
    val text: String,
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val size: Float,
    val color: String = "#000000",
    val align: String = "center",
    val font: String = "sans",
    val bold: Boolean = false,
    val italic: Boolean = false,
) {
    companion object {
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy")

        /** Thay `{ngay}` bằng ngày xuất `dd/MM/yyyy` và `{buoi}` bằng tên Buổi. */
        fun resolve(text: String, sessionName: String, dateMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
            text.replace("{ngay}", DATE_FORMAT.format(Instant.ofEpochMilli(dateMs).atZone(zone)))
                .replace("{buoi}", sessionName)
    }
}
