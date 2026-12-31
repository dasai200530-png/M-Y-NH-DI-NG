package com.tetherlut.app.video

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.tetherlut.edit.video.FitMode
import com.tetherlut.edit.video.FramePlacement
import com.tetherlut.edit.video.VideoSpec
import com.tetherlut.edit.video.VideoTimeline
import com.tetherlut.edit.video.template.FrameStyle
import com.tetherlut.edit.video.template.TextFont
import com.tetherlut.edit.video.template.VideoTemplate
import com.tetherlut.edit.video.template.TemplateRules
import com.tetherlut.edit.video.template.TemplateSlot
import com.tetherlut.edit.video.template.TextPos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min

/** Lấy khung hình intro/outro MP4 thành ảnh JPEG đã ghép khung PREP (30 khung/giây, tối đa 5 giây). */
object ClipFrames {
    /** Độ dài clip (ms) hoặc null nếu không đọc được. */
    suspend fun durationMs(file: File): Long? = withContext(Dispatchers.IO) {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(file.path)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        } catch (e: Exception) {
            null
        } finally {
            r.release()
        }
    }

    /** Ghi `<prefix>_<k>.jpg` vào [dir]; trả số khung đã ghi (0 nếu clip hỏng). */
    suspend fun extract(file: File, dir: File, prefix: String, log: (String) -> Unit): Int = withContext(Dispatchers.IO) {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(file.path)
            val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: return@withContext 0
            val count = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toIntOrNull() ?: 0
            val n = TemplateRules.clipFrames(dur)
            val params = MediaMetadataRetriever.BitmapParams().apply { preferredConfig = Bitmap.Config.RGB_565 }
            var written = 0
            for (k in 0 until n) {
                currentCoroutineContext().ensureActive()
                val tUs = k * 1_000_000L / VideoSpec.FPS
                val frame: Bitmap? = try {
                    if (count > 0) {
                        val idx = min(count - 1L, tUs * count / (dur * 1000)).toInt()
                        r.getFrameAtIndex(idx, params)
                    } else {
                        r.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    }
                } catch (e: Exception) {
                    null
                }
                val out = File(dir, "${prefix}_$k.jpg")
                if (frame == null) {
                    if (k == 0) return@withContext 0
                    File(dir, "${prefix}_${k - 1}.jpg").copyTo(out, overwrite = true)
                } else {
                    try {
                        val composed = ItemComposer.compose(frame, FramePlacement.place(frame.width, frame.height, FitMode.COVER))
                        try {
                            out.outputStream().use { check(composed.compress(Bitmap.CompressFormat.JPEG, 88, it)) }
                        } finally {
                            composed.recycle()
                        }
                    } finally {
                        frame.recycle()
                    }
                }
                written++
            }
            written
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("Mẫu video: không đọc được clip ${e.javaClass.simpleName}")
            0
        } finally {
            r.release()
        }
    }
}

/** Vẽ lớp phủ cỡ khung video (1080×1920, trong suốt): PNG của mẫu và chữ. */
object TemplateOverlays {
    private fun blank(w: Int, h: Int) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)

    private fun drawPng(canvas: Canvas, png: File) {
        val opts = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
            BitmapFactory.decodeFile(png.path, this)
            var s = 1
            while (outWidth / (s * 2) >= canvas.width && outHeight / (s * 2) >= canvas.height) s *= 2
            inSampleSize = s
            inJustDecodeBounds = false
        }
        val bmp = BitmapFactory.decodeFile(png.path, opts) ?: return
        try {
            canvas.drawBitmap(bmp, null, Rect(0, 0, canvas.width, canvas.height), Paint(Paint.FILTER_BITMAP_FLAG))
        } finally {
            bmp.recycle()
        }
    }

    /** Hình phủ của một ô (đi theo ảnh); null khi ô không có. */
    fun forSlot(png: File?, w: Int = VideoSpec.WIDTH, h: Int = VideoSpec.HEIGHT): Bitmap? =
        png?.let { f -> blank(w, h).also { drawPng(Canvas(it), f) } }

    /** Khung có sẵn, rồi khung PNG của mẫu, rồi logo trên cùng; null khi không có gì. */
    fun frame(style: FrameStyle, png: File?, logo: Bitmap?, w: Int = VideoSpec.WIDTH, h: Int = VideoSpec.HEIGHT): Bitmap? {
        if (style == FrameStyle.NONE && png == null && logo == null) return null
        val out = blank(w, h)
        val canvas = Canvas(out)
        FramePainter.draw(canvas, style)
        png?.let { drawPng(canvas, it) }
        logo?.let { canvas.drawBitmap(it, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG)) }
        return out
    }

    private fun typeface(font: TextFont): Typeface = when (font) {
        TextFont.SANS -> Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        TextFont.SERIF -> Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC)
        TextFont.CONDENSED -> Typeface.create("sans-serif-condensed", Typeface.BOLD)
        TextFont.MONO -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }

    /** Lớp chữ của một ô, đúng chỗ sẽ nằm trong khung hình; null khi ô không có chữ. */
    fun text(slot: TemplateSlot, template: VideoTemplate, w: Int = VideoSpec.WIDTH, h: Int = VideoSpec.HEIGHT): Bitmap? {
        if (slot.text.isBlank()) return null
        val out = blank(w, h)
        val canvas = Canvas(out)
        // Chữ nằm trên phần giấy trắng của polaroid thì phải là mực đen.
        val onPaper = template.frameStyle == FrameStyle.POLAROID && slot.textPos == TextPos.BOTTOM
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (onPaper) 0xFF2B2B2B.toInt() else 0xFFFFFFFF.toInt()
            textSize = w * slot.textSize.perMille / 1000f
            typeface = typeface(template.font)
        }
        val boxW = (w * (1 - 2 * VideoTimeline.CAPTION_LEFT)).toInt()
        fun layout() = StaticLayout.Builder.obtain(slot.text, 0, slot.text.length, paint, boxW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(3)
            .build()
        var layout = layout()
        // Phần giấy trắng chỉ vừa hai dòng nhỏ: chữ dài thì thu nhỏ lại. Khung điện ảnh thì tránh hai dải đen.
        val room = h * if (onPaper) 0.105f else if (template.frameStyle == FrameStyle.CINEMA) 0.2f else 0.3f
        while (layout.height > room && paint.textSize > w * 0.03f) {
            paint.textSize *= 0.92f
            layout = layout()
        }
        canvas.translate((w - boxW) / 2f, h * TemplateRules.captionY(slot.textPos, template.frameStyle) - layout.height / 2f)
        if (!onPaper) {
            // Quầng tối rộng rồi bóng sát chữ, để chữ trắng vẫn rõ trên áo trắng.
            paint.setShadowLayer(w * 0.034f, 0f, 0f, 0xA6000000.toInt())
            layout.draw(canvas)
            paint.setShadowLayer(w * 0.008f, 0f, w * 0.003f, 0xD9000000.toInt())
        }
        layout.draw(canvas)
        return out
    }
}
