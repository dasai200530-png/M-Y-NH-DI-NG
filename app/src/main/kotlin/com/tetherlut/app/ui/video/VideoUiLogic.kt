package com.tetherlut.app.ui.video

import com.tetherlut.edit.music.BeatGrid
import com.tetherlut.edit.music.Song
import com.tetherlut.edit.music.Songs
import com.tetherlut.edit.video.VideoDuration
import com.tetherlut.edit.video.VideoSpec
import com.tetherlut.edit.video.template.TemplateRules
import com.tetherlut.edit.video.template.VideoTemplate

/** Nhạc đang chọn cho video. */
sealed interface MusicPick {
    /** Nhạc đi kèm mẫu (kiểu tự động: không nhạc). */
    data object FromTemplate : MusicPick
    data object Silent : MusicPick
    data class Track(val id: String) : MusicPick
    data object Own : MusicPick
}

/** Kết quả dò phách của bài người dùng nạp. */
sealed interface BeatState {
    data object Idle : BeatState
    data object Listening : BeatState
    data class Found(val grid: BeatGrid) : BeatState
    data object Unclear : BeatState
}

/** Phần thuần của màn Video ngắn (kiểm thử được không cần Android). */
object VideoUiLogic {
    /** Bài có sẵn sẽ dùng, null khi dùng file của người dùng / của mẫu, hoặc không nhạc. */
    fun song(pick: MusicPick, template: VideoTemplate?): Song? = when (pick) {
        is MusicPick.Track -> Songs.byId(pick.id)
        MusicPick.FromTemplate -> template?.takeIf { it.music == null }?.let { Songs.byId(it.track) }
        else -> null
    }

    /** Lưới phách để cắt ảnh theo, null khi không biết nhịp hoặc người dùng tắt. */
    fun beat(on: Boolean, pick: MusicPick, template: VideoTemplate?, own: BeatState): BeatGrid? = when {
        !on || template == null -> null
        pick == MusicPick.Own -> (own as? BeatState.Found)?.grid
        else -> song(pick, template)?.grid
    }

    /** Mẫu đúng như sẽ dựng: chữ đã đổi, ảnh đã cắt theo nhịp. */
    fun prepare(template: VideoTemplate, texts: Map<Int, String>, beat: BeatGrid?): VideoTemplate {
        val worded = TemplateRules.withTexts(template, texts)
        return if (beat == null) worded else TemplateRules.onBeat(worded, beat)
    }

    fun createDisabledReason(
        selected: Int,
        running: Boolean,
        musicLoading: Boolean,
        selfChecking: Boolean = false,
        template: VideoTemplate? = null,
        findingBeat: Boolean = false,
    ): String? = when {
        selfChecking -> "Đang kiểm tra dựng video"
        running -> "Đang dựng một video khác"
        musicLoading -> "Đang đọc file nhạc…"
        findingBeat -> "Đang dò nhịp của bài…"
        template != null -> TemplateRules.problem(
            TemplateRules.plan(template, selected),
        )
        else -> VideoDuration.countProblem(selected)
    }

    /** Ước lượng độ dài video theo mẫu (intro/outro tính tối đa) để kiểm tra chỗ trống và nhạc. */
    fun templateEstimateMs(template: VideoTemplate, selected: Int): Int {
        val plan = TemplateRules.plan(template, selected)
        val clips = listOfNotNull(template.intro, template.outro).size *
            TemplateRules.MAX_CLIP_MS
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
