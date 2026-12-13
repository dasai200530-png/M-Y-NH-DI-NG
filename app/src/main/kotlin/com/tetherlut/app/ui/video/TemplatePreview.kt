package com.tetherlut.app.ui.video

import android.graphics.Bitmap
import android.graphics.Canvas as BitmapCanvas
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import com.tetherlut.app.video.TemplateOverlays
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.video.FitMode
import com.tetherlut.edit.video.FramePlacement
import com.tetherlut.edit.video.VideoTimeline
import com.tetherlut.edit.video.template.TemplateRules
import com.tetherlut.edit.video.template.VideoTemplate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val PW = 360
private const val PH = 640

/** Ảnh nhỏ đã ghép khung, lớp phủ từng ô, khung viền và dòng thời gian để xem trước. */
private class PreviewData(
    val items: List<Bitmap>,
    val overlays: Map<Int, Bitmap>,
    val frame: Bitmap?,
    val timeline: VideoTimeline,
) {
    fun recycle() {
        items.forEach { it.recycle() }
        overlays.values.forEach { it.recycle() }
        frame?.recycle()
    }
}

/** Ghép ảnh nhỏ lên khung 9:16 (nền mờ khi ảnh không vừa khung), giống bước chuẩn bị khi dựng thật. */
private fun composeSmall(src: Bitmap?, mode: FitMode): Bitmap {
    val out = Bitmap.createBitmap(PW, PH, Bitmap.Config.ARGB_8888)
    val canvas = BitmapCanvas(out)
    if (src == null) {
        canvas.drawColor(0xFF2A2F3A.toInt())
        return out
    }
    val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    val p = FramePlacement.place(src.width, src.height, mode, PW, PH)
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

private suspend fun loadPreview(
    app: TetherApp,
    session: Session,
    keys: List<String>,
    collageKeys: Map<String, String?>,
    template: VideoTemplate,
): PreviewData {
    val plan = TemplateRules.plan(template, keys.size)
    val used = keys.take(plan.slots.size)
    val items = ArrayList<Bitmap>()
    val modes = ArrayList<FitMode>()
    val overlays = HashMap<Int, Bitmap>()
    try {
        for (key in used) {
            val isCollage = key.startsWith("c:")
            val src: Bitmap? = try {
                if (!isCollage) {
                    app.thumbnails.get(session, key.substring(2))
                } else {
                    val collage = session.collages.firstOrNull { it.id == key.substring(2) }
                    val ck = collageKeys[key.substring(2)]
                    if (collage != null && ck != null) app.collageThumbnails.forCollage(session, collage, ck) else null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            val mode = if (src == null) FitMode.COVER else FitMode.of(src.width, src.height, isCollage)
            // Ảnh nhỏ thuộc bộ nhớ đệm chung: chỉ đọc, không recycle.
            items.add(withContext(Dispatchers.Default) { composeSmall(src, mode) })
            modes.add(mode)
        }
        withContext(Dispatchers.IO) {
            for ((k, slot) in plan.slots.withIndex()) {
                TemplateOverlays.forSlot(slot, app.videoTemplates.asset(template, slot.overlay), PW, PH)?.let { overlays[k] = it }
            }
        }
        val frame = withContext(Dispatchers.IO) {
            TemplateOverlays.frame(app.videoTemplates.asset(template, template.frame), null, PW, PH)
        }
        return PreviewData(items, overlays, frame, TemplateRules.timeline(template, plan, modes))
    } catch (e: Throwable) {
        items.forEach { it.recycle() }
        overlays.values.forEach { it.recycle() }
        throw e
    }
}

/** Xem trước mẫu với ảnh khách đã chọn (chạy lặp, không tiếng). Intro/outro chỉ có trong video thật. */
@Composable
fun TemplatePreviewDialog(
    app: TetherApp,
    session: Session,
    keys: List<String>,
    collageKeys: Map<String, String?>,
    template: VideoTemplate,
    onDismiss: () -> Unit,
) {
    val data by produceState<PreviewData?>(null, template, keys) {
        value = try {
            loadPreview(app, session, keys, collageKeys, template)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            app.log("Mẫu video: xem trước lỗi ${e.javaClass.simpleName}")
            null
        }
    }
    DisposableEffect(data) {
        val d = data
        onDispose { d?.recycle() }
    }
    var t by remember { mutableDoubleStateOf(0.0) }
    LaunchedEffect(data) {
        val d = data ?: return@LaunchedEffect
        val start = withFrameMillis { it }
        while (true) {
            withFrameMillis { now -> t = ((now - start) % d.timeline.totalMs).toDouble() }
        }
    }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(template.name, style = MaterialTheme.typography.titleMedium)
                Box(
                    Modifier.fillMaxWidth().aspectRatio(9f / 16f).background(Color.Black),
                    contentAlignment = Alignment.Center,
                ) {
                    val d = data
                    if (d == null) {
                        CircularProgressIndicator()
                    } else {
                        PreviewCanvas(d, t)
                    }
                }
                if (template.intro != null || template.outro != null) {
                    Text(stringResource(R.string.vt_preview_clips), style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.video_close))
                }
            }
        }
    }
}

@Composable
private fun PreviewCanvas(d: PreviewData, tMs: Double) {
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    Canvas(Modifier.fillMaxSize()) {
        val frame = d.timeline.frameAt(tMs)
        val w = size.width
        val h = size.height
        drawIntoCanvas { c ->
            val nc = c.nativeCanvas
            fun dst(l: Float, tp: Float, r: Float, b: Float) =
                Rect((l * w).toInt(), (tp * h).toInt(), (r * w).toInt(), (b * h).toInt())
            for (layer in frame.layers) {
                val bmp = d.items.getOrNull(layer.item) ?: continue
                val cr = layer.crop
                val src = Rect(
                    (cr.left * bmp.width).toInt(), (cr.top * bmp.height).toInt(),
                    (cr.right * bmp.width).toInt(), (cr.bottom * bmp.height).toInt(),
                )
                val ds = layer.dest
                paint.alpha = (layer.alpha * 255).toInt().coerceIn(0, 255)
                val dr = dst(ds.left, ds.top, ds.right, ds.bottom)
                nc.drawBitmap(bmp, src, dr, paint)
                d.overlays[layer.item]?.let { nc.drawBitmap(it, null, dr, paint) }
            }
            d.frame?.let {
                paint.alpha = (frame.logoAlpha * 255).toInt().coerceIn(0, 255)
                nc.drawBitmap(it, null, dst(0f, 0f, 1f, 1f), paint)
            }
            paint.alpha = 255
        }
    }
}
