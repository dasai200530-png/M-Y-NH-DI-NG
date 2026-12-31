package com.tetherlut.edit.video.template

import com.tetherlut.edit.video.FitMode
import com.tetherlut.edit.video.Segment
import com.tetherlut.edit.video.Transition
import com.tetherlut.edit.video.VideoSpec
import com.tetherlut.edit.video.VideoTimeline
import kotlinx.serialization.json.Json

/** Loại file một mẫu được phép chứa. */
enum class AssetKind(val extensions: Set<String>) {
    IMAGE(setOf("png")),
    AUDIO(setOf("mp3", "m4a", "aac", "wav", "ogg")),
    VIDEO(setOf("mp4")),
}

/** Ảnh nào vào ô nào, và câu báo cho người dùng khi số ảnh khác số ô. */
data class TemplatePlan(val slots: List<TemplateSlot>, val notice: String?) {
    val photoMs: Int get() = slots.sumOf { it.durationMs }
}

object TemplateRules {
    const val MAX_SLOTS = VideoSpec.MAX_ITEMS
    const val MIN_SLOT_MS = 500
    const val MAX_SLOT_MS = 10_000
    const val MAX_TRANSITION_MS = 2_000
    const val MAX_PHOTO_MS = 90_000
    const val MAX_CLIP_MS = 5_000
    const val MAX_TEXT = 60
    const val MAX_NAME = 40
    const val MAX_ASSET_BYTES = 60L * 1024 * 1024
    const val MAX_ZIP_BYTES = 200L * 1024 * 1024

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        prettyPrint = true
    }

    private val ASSET_NAME = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$")
    private val ID = Regex("^[A-Za-z0-9-]{1,64}$")

    fun idOk(id: String): Boolean = ID.matches(id)

    fun extensionOf(name: String): String = name.substringAfterLast('.', "").lowercase()

    fun kindOf(name: String): AssetKind? = AssetKind.entries.firstOrNull { extensionOf(name) in it.extensions }

    /** Tên file an toàn: chỉ chữ/số/._-, không thư mục, không "..", đúng loại. */
    fun assetNameOk(name: String, kind: AssetKind? = null): Boolean {
        if (!ASSET_NAME.matches(name) || ".." in name) return false
        val k = kindOf(name) ?: return false
        return kind == null || k == kind
    }

    private fun asset(name: String?, kind: AssetKind): String? = name?.takeIf { assetNameOk(it, kind) }

    /** Ép mọi giá trị về giới hạn; bỏ tên file không hợp lệ. Không trả mẫu rỗng ô. */
    fun normalize(t: VideoTemplate): VideoTemplate {
        val slots = t.slots.take(MAX_SLOTS).map { s ->
            s.copy(
                durationMs = s.durationMs.coerceIn(MIN_SLOT_MS, MAX_SLOT_MS),
                text = s.text.replace('\n', ' ').trim().take(MAX_TEXT),
                overlay = asset(s.overlay, AssetKind.IMAGE),
            )
        }.ifEmpty { listOf(TemplateSlot()) }
        return t.copy(
            name = t.name.trim().take(MAX_NAME).ifEmpty { "Mẫu không tên" },
            slots = slots,
            transitionMs = t.transitionMs.coerceIn(0, MAX_TRANSITION_MS),
            music = asset(t.music, AssetKind.AUDIO),
            musicName = t.musicName?.trim()?.take(MAX_NAME)?.takeIf { t.music != null },
            frame = asset(t.frame, AssetKind.IMAGE),
            intro = asset(t.intro, AssetKind.VIDEO),
            outro = asset(t.outro, AssetKind.VIDEO),
        )
    }

    fun encode(t: VideoTemplate): String = json.encodeToString(VideoTemplate.serializer(), normalize(t))

    /** null khi JSON hỏng hoặc id không hợp lệ. */
    fun decode(text: String): VideoTemplate? = try {
        normalize(json.decodeFromString(VideoTemplate.serializer(), text)).takeIf { idOk(it.id) }
    } catch (e: Exception) {
        null
    }

    /** Chia ảnh vào ô: thừa ảnh thì dùng các ảnh đầu, thiếu ảnh thì video ngắn hơn (chỉ dùng các ô đầu). */
    fun plan(t: VideoTemplate, photoCount: Int): TemplatePlan {
        val n = t.slots.size
        val used = t.slots.take(photoCount.coerceAtLeast(0))
        val notice = when {
            photoCount > n -> "Mẫu có $n ô: dùng $n ảnh đầu bạn chọn"
            photoCount in 1 until n -> "Mẫu có $n ô, bạn chọn $photoCount ảnh: video sẽ ngắn hơn"
            else -> null
        }
        return TemplatePlan(used, notice)
    }

    /** Lý do chưa dựng được, hoặc null. */
    fun problem(plan: TemplatePlan): String? = when {
        plan.slots.isEmpty() -> "Chọn ít nhất 1 ảnh"
        plan.photoMs > MAX_PHOTO_MS -> "Mẫu dài quá ${MAX_PHOTO_MS / 1000} giây"
        else -> null
    }

    /**
     * Các đoạn của video: [introFrames] khung đầu (30 khung/giây), rồi từng ô ảnh, rồi [outroFrames] khung cuối.
     * Khung intro/outro đứng yên, cắt thẳng, không in khung viền/logo.
     */
    fun segments(
        t: VideoTemplate,
        plan: TemplatePlan,
        modes: List<FitMode>,
        introFrames: Int = 0,
        outroFrames: Int = 0,
    ): List<Segment> {
        require(modes.size == plan.slots.size)
        val frameMs = 1000.0 / VideoSpec.FPS
        val still = SlotMotion.STILL.motion
        fun clip(n: Int) = List(n) { Segment(frameMs, still, FitMode.COVER, Transition.CUT, 0.0, decorate = false) }
        val photos = plan.slots.mapIndexed { i, s ->
            val tr = s.transition ?: t.transition
            Segment(s.durationMs.toDouble(), s.motion.motion, modes[i], tr, t.transitionMs.toDouble())
        }
        return clip(introFrames) + photos + clip(outroFrames)
    }

    fun timeline(t: VideoTemplate, plan: TemplatePlan, modes: List<FitMode>, introFrames: Int = 0, outroFrames: Int = 0): VideoTimeline =
        VideoTimeline.of(segments(t, plan, modes, introFrames, outroFrames))

    /** Số khung lấy từ một clip MP4 dài [durationMs] (tối đa [MAX_CLIP_MS]). */
    fun clipFrames(durationMs: Long): Int =
        ((durationMs.coerceIn(0, MAX_CLIP_MS.toLong()) * VideoSpec.FPS) / 1000).toInt()

    /** Mẫu mới từ một mẫu khác (để sửa): id mới, bỏ dấu dựng sẵn. */
    fun copyOf(t: VideoTemplate, newId: String, name: String = t.name + " (bản sao)"): VideoTemplate =
        normalize(t.copy(id = newId, name = name))

    fun blank(id: String): VideoTemplate =
        VideoTemplate(id = id, name = "Mẫu mới", slots = List(6) { TemplateSlot(motion = if (it % 2 == 0) SlotMotion.ZOOM_IN else SlotMotion.ZOOM_OUT) })
}
