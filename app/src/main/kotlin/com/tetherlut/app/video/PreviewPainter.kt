package com.tetherlut.app.video

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import com.tetherlut.edit.video.FitMode
import com.tetherlut.edit.video.FramePlacement
import com.tetherlut.edit.video.NormRect
import com.tetherlut.edit.video.VideoTimeline
import com.tetherlut.edit.video.template.TemplateRules
import com.tetherlut.edit.video.template.VideoTemplate
import java.io.File

/**
 * Bản nhỏ của video: cùng dòng thời gian, cùng khung và chữ với lúc dựng thật, vẽ bằng Canvas thay cho GPU.
 * Dùng cho màn xem trước và ảnh bìa của mẫu.
 */
class PreviewPainter(
    private val items: List<Bitmap>,
    private val overlays: Map<Int, Bitmap>,
    private val texts: Map<Int, Bitmap>,
    private val frame: Bitmap?,
    val timeline: VideoTimeline,
) {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    private fun NormRect.on(w: Float, h: Float) = RectF(left * w, top * h, right * w, bottom * h)

    private fun NormRect.of(b: Bitmap) =
        Rect((left * b.width).toInt(), (top * b.height).toInt(), (right * b.width).toInt(), (bottom * b.height).toInt())

    private fun alpha(a: Float) {
        paint.alpha = (a * 255).toInt().coerceIn(0, 255)
    }

    fun draw(canvas: Canvas, w: Float, h: Float, tMs: Double) {
        val f = timeline.frameAt(tMs)
        for (layer in f.layers) {
            val bmp = items.getOrNull(layer.item) ?: continue
            alpha(layer.alpha)
            paint.colorFilter = if (layer.gain > 1f) {
                ColorMatrixColorFilter(ColorMatrix().apply { setScale(layer.gain, layer.gain, layer.gain, 1f) })
            } else {
                null
            }
            val dest = layer.dest.on(w, h)
            canvas.drawBitmap(bmp, layer.crop.of(bmp), dest, paint)
            paint.colorFilter = null
            overlays[layer.item]?.let { canvas.drawBitmap(it, null, dest, paint) }
        }
        frame?.let {
            alpha(f.logoAlpha)
            canvas.drawBitmap(it, null, RectF(0f, 0f, w, h), paint)
        }
        for (t in f.texts) {
            val bmp = texts[t.item] ?: continue
            alpha(t.alpha)
            canvas.drawBitmap(bmp, t.crop.of(bmp), t.dest.on(w, h), paint)
        }
        alpha(1f)
    }

    fun recycle() {
        items.forEach { it.recycle() }
        overlays.values.forEach { it.recycle() }
        texts.values.forEach { it.recycle() }
        frame?.recycle()
    }

    companion object {
        /** Ghép ảnh nhỏ lên khung 9:16 (nền mờ khi ảnh không vừa khung), giống bước chuẩn bị khi dựng thật. */
        fun compose(src: Bitmap?, mode: FitMode, w: Int, h: Int): Bitmap {
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            if (src == null) {
                canvas.drawPaint(Paint().apply {
                    shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), 0xFF3B6EA8.toInt(), 0xFF1A2233.toInt(), Shader.TileMode.CLAMP)
                })
                return out
            }
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)
            val p = FramePlacement.place(src.width, src.height, mode, w, h)
            p.backdrop?.let { b ->
                val small = Bitmap.createScaledBitmap(src, (b.w / 24).coerceAtLeast(1), (b.h / 24).coerceAtLeast(1), true)
                canvas.drawBitmap(small, null, Rect(b.x, b.y, b.x + b.w, b.y + b.h), paint)
                if (small !== src) small.recycle()
                canvas.drawColor(0x59000000)
            }
            val f = p.foreground
            canvas.drawBitmap(src, null, Rect(f.x, f.y, f.x + f.w, f.y + f.h), paint)
            return out
        }

        /**
         * [photos] là ảnh nhỏ (null = không đọc được) kèm cách khớp khung, đúng thứ tự ô. Ảnh nguồn chỉ được đọc, không recycle.
         * [asset] trả file PNG của mẫu theo tên.
         */
        fun build(template: VideoTemplate, photos: List<Pair<Bitmap?, FitMode>>, w: Int, h: Int, asset: (String?) -> File?): PreviewPainter {
            val plan = TemplateRules.plan(template, photos.size)
            val used = photos.take(plan.slots.size)
            val items = used.map { (b, mode) -> compose(b, mode, w, h) }
            val overlays = HashMap<Int, Bitmap>()
            val texts = HashMap<Int, Bitmap>()
            for ((k, slot) in plan.slots.withIndex()) {
                TemplateOverlays.forSlot(asset(slot.overlay), w, h)?.let { overlays[k] = it }
                TemplateOverlays.text(slot, template, w, h)?.let { texts[k] = it }
            }
            val frame = TemplateOverlays.frame(template.frameStyle, asset(template.frame), null, w, h)
            return PreviewPainter(items, overlays, texts, frame, TemplateRules.timeline(template, plan, used.map { it.second }))
        }

        /** Ảnh bìa của mẫu: ô đầu lúc khung và chữ đã hiện đủ. */
        fun cover(template: VideoTemplate, photo: Pair<Bitmap?, FitMode>, w: Int, h: Int, asset: (String?) -> File?): Bitmap {
            val at = (template.slots.firstOrNull { it.text.isNotBlank() } ?: template.slots.first())
            val single = template.copy(slots = listOf(at, at.copy(text = "", overlay = null)))
            val p = build(single, listOf(photo, photo), w, h, asset)
            try {
                val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                p.draw(Canvas(out), w.toFloat(), h.toFloat(), at.durationMs * 0.6)
                return out
            } finally {
                p.recycle()
            }
        }
    }
}
