package com.tetherlut.edit.logo

import com.tetherlut.edit.store.LogoSettings
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable

@Serializable
enum class LogoPosition { TOP_LEFT, TOP_CENTER, TOP_RIGHT, MIDDLE_LEFT, CENTER, MIDDLE_RIGHT, BOTTOM_LEFT, BOTTOM_CENTER, BOTTOM_RIGHT }

/** Khung logo trên ảnh (điểm ảnh): góc trên trái `(x, y)`, rộng `w`, cao `h`. */
data class LogoRect(val x: Int, val y: Int, val w: Int, val h: Int)

object LogoLayout {
    /** Khung vẽ logo [logoW]×[logoH] lên ảnh [imageW]×[imageH]; luôn nằm trong ảnh, cao không quá 50% cạnh ngắn. */
    fun rect(imageW: Int, imageH: Int, logoW: Int, logoH: Int, s: LogoSettings): LogoRect {
        val base = minOf(imageW, imageH)
        var lw = (base * s.sizePct / 100.0).roundToInt().coerceAtLeast(1)
        var lh = (lw.toDouble() * logoH / logoW).roundToInt().coerceAtLeast(1)
        if (lh > 0.5 * base) {
            lh = (0.5 * base).roundToInt().coerceAtLeast(1)
            lw = (lh.toDouble() * logoW / logoH).roundToInt().coerceAtLeast(1)
        }
        lw = lw.coerceAtMost(imageW)
        lh = lh.coerceAtMost(imageH)
        val m = (base * s.marginPct / 100.0).roundToInt()
        val col = s.position.ordinal % 3
        val row = s.position.ordinal / 3
        val x = when (col) { 0 -> m; 1 -> (imageW - lw) / 2; else -> imageW - m - lw }
        val y = when (row) { 0 -> m; 1 -> (imageH - lh) / 2; else -> imageH - m - lh }
        return LogoRect(x.coerceIn(0, imageW - lw), y.coerceIn(0, imageH - lh), lw, lh)
    }

    /**
     * Khóa phần "đầu ra" của một ảnh (khung cắt rồi logo) để so với `saved.renderKey`;
     * [logoKey] = khóa logo thật sự đã in (mặc định theo cài đặt).
     */
    fun photoKey(s: LogoSettings, logoKey: String? = key(s)): String? =
        listOfNotNull(ExportCropLayout.key(s.crop), logoKey).joinToString(";").ifEmpty { null }

    /** Khóa đưa vào khóa render; null khi không in logo (tắt hoặc chưa chọn tệp). */
    fun key(s: LogoSettings): String? =
        if (!s.onSave || s.fileHash == null) null
        else "logo=${s.fileHash},${s.position},${s.sizePct},${s.opacityPct},${s.marginPct}"
}
