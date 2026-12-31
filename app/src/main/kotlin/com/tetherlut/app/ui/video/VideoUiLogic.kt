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
        template: com.tetherlut.edit.video.template.VideoTemplate? = null,
    ): String? = when {
        selfChecking -> "Đang kiểm tra dựng video"
        running -> "Đang dựng một video khác"
        musicLoading -> "Đang đọc file nhạc…"
        template != null -> com.tetherlut.edit.video.template.TemplateRules.problem(
            com.tetherlut.edit.video.template.TemplateRules.plan(template, selected),
        )
        else -> VideoDuration.countProblem(selected)
    }

    /** Ước lượng độ dài video theo mẫu (intro/outro tính tối đa) để kiểm tra chỗ trống và nhạc. */
    fun templateEstimateMs(template: com.tetherlut.edit.video.template.VideoTemplate, selected: Int): Int {
        val plan = com.tetherlut.edit.video.template.TemplateRules.plan(template, selected)
        val clips = listOfNotNull(template.intro, template.outro).size *
            com.tetherlut.edit.video.template.TemplateRules.MAX_CLIP_MS
        return (plan.photoMs + clips).coerceAtLeast(1000)
    }

    /** Thêm/bỏ [key] giữ thứ tự chọn; quá tối đa thì trả danh sách cũ kèm thông báo. */
    fun toggle(selection: List<String>, key: String): Pair<List<String>, String?> = when {
        key in selection -> selection.filter { it != key } to null
        selection.size >= VideoSpec.MAX_ITEMS -> selection to "Chọn tối đa ${VideoSpec.MAX_ITEMS} ảnh"
        else -> (selection + key) to null
    }

    /** "2,5" giây (một chữ số thập phân, dấu phẩy kiểu Việt). */
    fun seconds(ms: Int): String {
        val tenths = (ms + 50) / 100
        val whole = tenths / 10
        val frac = tenths % 10
        return if (frac == 0) "$whole" else "$whole,$frac"
    }

    /** Tên file gói mẫu: bỏ dấu và ký tự lạ. */
    fun zipName(name: String): String {
        val plain = java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .replace('đ', 'd').replace('Đ', 'D')
            .replace(Regex("[^A-Za-z0-9]+"), "-")
            .trim('-')
            .take(40)
        return "mau-video-" + plain.ifEmpty { "tetherlut" }.lowercase() + ".zip"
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
