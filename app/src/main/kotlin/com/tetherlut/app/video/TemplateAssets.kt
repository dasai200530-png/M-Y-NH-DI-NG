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

    /** Lớp phủ của một ô; null khi ô không có PNG lẫn chữ. */
    fun forSlot(slot: TemplateSlot, png: File?, w: Int = VideoSpec.WIDTH, h: Int = VideoSpec.HEIGHT): Bitmap? {
        if (png == null && slot.text.isBlank()) return null
        val out = blank(w, h)
        val canvas = Canvas(out)
        png?.let { drawPng(canvas, it) }
        if (slot.text.isNotBlank()) drawText(canvas, slot)
        return out
    }

    /** Khung viền cả video (PNG) rồi logo đè lên trên; null khi không có gì. */
    fun frame(png: File?, logo: Bitmap?, w: Int = VideoSpec.WIDTH, h: Int = VideoSpec.HEIGHT): Bitmap? {
        if (png == null && logo == null) return null
        val out = blank(w, h)
        val canvas = Canvas(out)
        png?.let { drawPng(canvas, it) }
        logo?.let { canvas.drawBitmap(it, 0f, 0f, null) }
        return out
    }

    fun drawText(canvas: Canvas, slot: TemplateSlot) {
        val w = canvas.width
        val h = canvas.height
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textSize = w * slot.textSize.perMille / 1000f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setShadowLayer(w * 0.012f, 0f, w * 0.004f, 0xB0000000.toInt())
        }
        val boxW = (w * 0.86f).toInt()
        val layout = StaticLayout.Builder.obtain(slot.text, 0, slot.text.length, paint, boxW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(3)
            .build()
        val top = when (slot.textPos) {
            TextPos.TOP -> h * 0.10f
            TextPos.CENTER -> (h - layout.height) / 2f
            TextPos.BOTTOM -> h * 0.86f - layout.height
        }
        canvas.save()
        canvas.translate((w - boxW) / 2f, top)
        layout.draw(canvas)
        canvas.restore()
    }
}
