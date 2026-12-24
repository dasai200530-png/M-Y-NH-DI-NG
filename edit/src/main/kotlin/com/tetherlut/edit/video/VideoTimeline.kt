package com.tetherlut.edit.video

import com.tetherlut.edit.video.template.TextAnim
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Một mục trên dòng thời gian. [transition]/[transitionMs] là cách mục này *đi vào* (chồng lên mục trước);
 * [decorate] = có in khung viền/logo của cả video lên khung hình khi mục này ở trên cùng.
 */
data class TimelineItem(
    val index: Int,
    val startMs: Double,
    val endMs: Double,
    val motion: Motion,
    val mode: FitMode,
    val transition: Transition = Transition.CROSSFADE,
    val transitionMs: Double = 0.0,
    val decorate: Boolean = true,
    val caption: Caption? = null,
    /** Lúc mục sau bắt đầu đi vào: chữ của mục này phải tắt xong trước đó. */
    val nextMs: Double = endMs,
    val window: NormRect = FULL,
)

/** Chữ của một mục: cách hiện và tâm dòng chữ theo chiều cao (0..1). */
data class Caption(val anim: TextAnim, val centerY: Float)

/** Một đoạn để dựng dòng thời gian: [durationMs] là phần thời gian riêng của mục, chưa tính phần chồng. */
data class Segment(
    val durationMs: Double,
    val motion: Motion,
    val mode: FitMode,
    val transition: Transition,
    val transitionMs: Double,
    val decorate: Boolean = true,
    val caption: Caption? = null,
    /** Phần khung hình dành cho ảnh (khung viền che phần còn lại). */
    val window: NormRect = FULL,
)

private val FULL = NormRect(0f, 0f, 1f, 1f)

/** [crop] trong ảnh đã chuẩn bị, [dest] trong khung video; cả hai chuẩn hoá. */
data class Layer(val item: Int, val crop: NormRect, val dest: NormRect, val alpha: Float, val gain: Float = 1f)

/** Lớp chữ cỡ cả khung hình của mục [item], vẽ trên cùng (trên cả khung viền). */
data class TextLayer(val item: Int, val crop: NormRect, val dest: NormRect, val alpha: Float)

/** [layers].gain > 1 = ảnh chớp sáng. */
data class FrameDraw(val layers: List<Layer>, val logoAlpha: Float, val texts: List<TextLayer> = emptyList())

class VideoTimeline(val totalMs: Int, val items: List<TimelineItem>) {
    init {
        require(totalMs > 0 && items.isNotEmpty())
    }

    /** Kiểu tự động: chia đều thời lượng cho các ảnh. */
    constructor(totalMs: Int, style: VideoStyle, modes: List<FitMode>) : this(totalMs, uniform(totalMs, style, modes))

    companion object {
        private const val EPS = 1e-6

        /** Chuyển cảnh không dài quá 40% phần riêng của mục đi vào. */
        const val MAX_TRANSITION_SHARE = 0.4
        private const val FLASH_GAIN = 2.2f
        private const val CAPTION_IN_MS = 550.0
        private const val CAPTION_OUT_MS = 220.0

        /** Lề trái, phải của dòng chữ (phần bề ngang khung). */
        const val CAPTION_LEFT = 0.07f

        private fun uniform(totalMs: Int, style: VideoStyle, modes: List<FitMode>): List<TimelineItem> {
            require(totalMs > 0 && modes.isNotEmpty())
            val slot = totalMs.toDouble() / modes.size
            val transitionMs = min(style.transitionMs.toDouble(), MAX_TRANSITION_SHARE * slot)
            return modes.mapIndexed { i, mode ->
                val end = if (i == modes.size - 1) totalMs.toDouble() else (i + 1) * slot + transitionMs
                TimelineItem(
                    i, i * slot, end, style.motions[i % style.motions.size], mode,
                    style.transition, if (i == 0) 0.0 else transitionMs,
                )
            }
        }

        /** Dòng thời gian theo từng đoạn (mẫu video): mỗi đoạn có độ dài, chuyển cảnh riêng. */
        fun of(segments: List<Segment>): VideoTimeline {
            require(segments.isNotEmpty())
            val starts = DoubleArray(segments.size)
            var t = 0.0
            for ((i, s) in segments.withIndex()) {
                require(s.durationMs > 0)
                starts[i] = t
                t += s.durationMs
            }
            val total = max(1, t.roundToInt())
            fun incoming(i: Int): Double {
                val s = segments[i]
                if (i == 0 || s.transition == Transition.CUT) return 0.0
                return min(max(0.0, s.transitionMs), MAX_TRANSITION_SHARE * s.durationMs)
            }
            val items = segments.mapIndexed { i, s ->
                val end = if (i == segments.size - 1) total.toDouble() else starts[i + 1] + incoming(i + 1)
                val next = if (i == segments.size - 1) total.toDouble() else starts[i + 1]
                TimelineItem(i, starts[i], end, s.motion, s.mode, s.transition, incoming(i), s.decorate, s.caption, next, s.window)
            }
            return VideoTimeline(total, items)
        }
    }

    val frameCount: Int = totalMs * VideoSpec.FPS / 1000

    fun timeMsOf(frame: Int): Double = frame * 1000.0 / VideoSpec.FPS

    fun ptsUs(frame: Int): Long = frame * 1_000_000L / VideoSpec.FPS

    fun liveItems(tMs: Double): IntRange {
        var first = -1
        var last = -1
        for (item in items) {
            if (tMs >= item.startMs - EPS && tMs < item.endMs - EPS) {
                if (first < 0) first = item.index
                last = item.index
            }
        }
        if (first < 0) {
            val i = if (tMs < 0) 0 else items.size - 1
            return i..i
        }
        return first..last
    }

    fun frameAt(tMs: Double): FrameDraw {
        val live = liveItems(tMs)
        val global = max(
            0.0,
            min(1.0, min(tMs / VideoSpec.FADE_IN_MS, (totalMs - tMs) / VideoSpec.FADE_OUT_MS)),
        ).toFloat()
        val full = FULL

        fun layer(i: Int, dest: NormRect, alpha: Float, gain: Float = 1f): Layer {
            val it = items[i]
            val span = it.endMs - it.startMs
            val progress = if (span <= 0) 0f else ((tMs - it.startMs) / span).coerceIn(0.0, 1.0).toFloat()
            return Layer(i, KenBurns.crop(it.motion, progress, it.mode), dest.inside(it.window), alpha * global, gain)
        }

        val layers = ArrayList<Layer>(2)
        val out = live.first
        val inc = live.last
        val incItem = items[inc]
        if (out == inc || incItem.transitionMs <= 0.0) {
            layers.add(layer(inc, full, 1f))
        } else {
            val p = ((tMs - incItem.startMs) / incItem.transitionMs).coerceIn(0.0, 1.0)
            val e = (p * p * (3 - 2 * p)).toFloat()
            when (incItem.transition) {
                Transition.CROSSFADE -> {
                    layers.add(layer(out, full, 1f))
                    layers.add(layer(inc, full, e))
                }
                Transition.DIP_BLACK ->
                    if (e < 0.5f) layers.add(layer(out, full, 1f - 2f * e))
                    else layers.add(layer(inc, full, 2f * e - 1f))
                Transition.SLIDE_UP -> {
                    layers.add(layer(out, NormRect(0f, -e, 1f, 1f - e), 1f))
                    layers.add(layer(inc, NormRect(0f, 1f - e, 1f, 2f - e), 1f))
                }
                Transition.SLIDE_LEFT -> {
                    layers.add(layer(out, NormRect(-e, 0f, 1f - e, 1f), 1f))
                    layers.add(layer(inc, NormRect(1f - e, 0f, 2f - e, 1f), 1f))
                }
                Transition.ZOOM -> {
                    // Ảnh mới phóng từ to về vừa khung trong lúc hiện dần.
                    val half = 0.5f * (1f + 0.3f * (1f - e))
                    layers.add(layer(out, full, 1f))
                    layers.add(layer(inc, NormRect(0.5f - half, 0.5f - half, 0.5f + half, 0.5f + half), e))
                }
                // Ảnh mới vào thẳng, cháy sáng rồi dịu xuống.
                Transition.FLASH -> layers.add(layer(inc, full, 1f, 1f + FLASH_GAIN * (1f - e)))
                Transition.CUT -> layers.add(layer(inc, full, 1f))
            }
        }
        val texts = live.mapNotNull { i -> items[i].let { it.caption?.let { c -> captionLayer(it, c, tMs, global) } } }
        return FrameDraw(layers, if (incItem.decorate) global else 0f, texts)
    }

    private fun NormRect.inside(w: NormRect): NormRect {
        if (w == FULL) return this
        val sx = w.right - w.left
        val sy = w.bottom - w.top
        return NormRect(w.left + left * sx, w.top + top * sy, w.left + right * sx, w.top + bottom * sy)
    }

    private fun captionLayer(item: TimelineItem, c: Caption, tMs: Double, global: Float): TextLayer? {
        val full = FULL
        // Chờ ảnh vào được nửa chừng rồi chữ mới hiện.
        val start = item.startMs + 0.5 * item.transitionMs
        val span = item.nextMs - start
        if (tMs < start - EPS || span <= 0) return null
        val out = min(CAPTION_OUT_MS, 0.25 * span)
        val last = item.nextMs >= totalMs - EPS
        // Chữ cuối cùng mờ theo cả video, không tự tắt sớm.
        val alphaOut = if (last) 1.0 else ((item.nextMs - tMs) / out).coerceIn(0.0, 1.0)
        val p = if (c.anim == TextAnim.NONE) 1.0 else ((tMs - start) / min(CAPTION_IN_MS, 0.4 * span)).coerceIn(0.0, 1.0)
        val ease = (1 - (1 - p) * (1 - p) * (1 - p)).toFloat()
        val alpha = (alphaOut * global).toFloat()
        if (alpha <= 0f) return null
        return when (c.anim) {
            TextAnim.NONE -> TextLayer(item.index, full, full, alpha)
            TextAnim.FADE -> TextLayer(item.index, full, full, alpha * ease)
            TextAnim.RISE -> {
                val dy = 0.05f * (1f - ease)
                TextLayer(item.index, full, NormRect(0f, dy, 1f, 1f + dy), alpha * ease)
            }
            TextAnim.POP -> {
                // Vượt quá cỡ thật một chút rồi về lại (ease-out-back).
                val q = p.toFloat() - 1f
                val s = 0.55f + 0.45f * (1f + 2.70158f * q * q * q + 1.70158f * q * q)
                TextLayer(
                    item.index, full,
                    NormRect(0.5f - 0.5f * s, c.centerY * (1f - s), 0.5f + 0.5f * s, c.centerY + (1f - c.centerY) * s),
                    alpha * min(1f, 3f * p.toFloat()),
                )
            }
            TextAnim.WIPE -> {
                val r = CAPTION_LEFT + (1f - 2f * CAPTION_LEFT) * ease
                val part = NormRect(0f, 0f, if (p >= 1.0) 1f else r, 1f)
                TextLayer(item.index, part, part, alpha)
            }
        }
    }
}

data class Residency(val upload: List<Int>, val drop: List<Int>, val prefetch: Int?)

object ItemResidency {
    fun plan(live: IntRange, resident: Set<Int>, itemCount: Int): Residency {
        val upload = live.filter { it !in resident }
        val drop = resident.filter { it < live.first }.sorted()
        val next = live.last + 1
        val prefetch = if (next < itemCount && next !in resident) next else null
        return Residency(upload, drop, prefetch)
    }
}
