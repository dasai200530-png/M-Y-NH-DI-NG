package com.tetherlut.edit.video

import kotlin.math.max
import kotlin.math.min

data class TimelineItem(
    val index: Int,
    val startMs: Double,
    val endMs: Double,
    val motion: Motion,
    val mode: FitMode,
)

/** [crop] trong ảnh đã chuẩn bị, [dest] trong khung video; cả hai chuẩn hoá. */
data class Layer(val item: Int, val crop: NormRect, val dest: NormRect, val alpha: Float)

data class FrameDraw(val layers: List<Layer>, val logoAlpha: Float)

class VideoTimeline(val totalMs: Int, val style: VideoStyle, modes: List<FitMode>) {
    init {
        require(totalMs > 0 && modes.isNotEmpty())
    }

    private val slot = totalMs.toDouble() / modes.size
    private val transitionMs = min(style.transitionMs.toDouble(), 0.4 * slot)

    val items: List<TimelineItem> = modes.mapIndexed { i, mode ->
        val end = if (i == modes.size - 1) totalMs.toDouble() else (i + 1) * slot + transitionMs
        TimelineItem(i, i * slot, end, style.motions[i % style.motions.size], mode)
    }

    val frameCount: Int = totalMs * VideoSpec.FPS / 1000

    fun timeMsOf(frame: Int): Double = frame * 1000.0 / VideoSpec.FPS

    fun ptsUs(frame: Int): Long = frame * 1_000_000L / VideoSpec.FPS

    fun liveItems(tMs: Double): IntRange {
        var first = -1
        var last = -1
        for (item in items) {
            if (tMs >= item.startMs && tMs < item.endMs) {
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
        val full = NormRect(0f, 0f, 1f, 1f)

        fun layer(i: Int, dest: NormRect, alpha: Float): Layer {
            val it = items[i]
            val span = it.endMs - it.startMs
            val progress = if (span <= 0) 0f else ((tMs - it.startMs) / span).coerceIn(0.0, 1.0).toFloat()
            return Layer(i, KenBurns.crop(it.motion, progress, it.mode), dest, alpha * global)
        }

        val layers = ArrayList<Layer>(2)
        if (live.first == live.last) {
            layers.add(layer(live.first, full, 1f))
        } else {
            val out = live.first
            val inc = live.last
            val p = ((tMs - items[inc].startMs) / transitionMs).coerceIn(0.0, 1.0)
            val e = (p * p * (3 - 2 * p)).toFloat()
            when (style.transition) {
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
            }
        }
        return FrameDraw(layers, global)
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
