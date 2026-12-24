package com.tetherlut.app.ui.video

import android.graphics.Bitmap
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
import com.tetherlut.app.video.PreviewPainter
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.video.FitMode
import com.tetherlut.edit.video.template.VideoTemplate
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val PW = 360
private const val PH = 640

/** Ảnh nhỏ của một mục (ảnh "p:" hoặc ảnh ghép "c:"); thuộc bộ nhớ đệm chung nên chỉ đọc, không recycle. */
internal suspend fun itemThumb(app: TetherApp, session: Session, key: String, collageKeys: Map<String, String?>): Bitmap? = try {
    if (!key.startsWith("c:")) {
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

private suspend fun loadPreview(
    app: TetherApp,
    session: Session,
    keys: List<String>,
    collageKeys: Map<String, String?>,
    template: VideoTemplate,
): PreviewPainter {
    val photos = keys.take(template.slots.size).map { key ->
        val src = itemThumb(app, session, key, collageKeys)
        src to if (src == null) FitMode.COVER else FitMode.of(src.width, src.height, key.startsWith("c:"))
    }
    return withContext(Dispatchers.Default) { PreviewPainter.build(template, photos, PW, PH) { app.videoTemplates.asset(template, it) } }
}

/** Xem trước mẫu với ảnh khách đã chọn, chạy lặp, có nhạc. Intro/outro chỉ có trong video thật. */
@Composable
fun TemplatePreviewDialog(
    app: TetherApp,
    session: Session,
    keys: List<String>,
    collageKeys: Map<String, String?>,
    template: VideoTemplate,
    player: MusicPlayer,
    /** File nhạc và chỗ bắt đầu (ms) cho video dài chừng này ms; null là không nhạc. */
    sound: suspend (Int) -> Pair<File, Long>?,
    onDismiss: () -> Unit,
) {
    val data by produceState<PreviewPainter?>(null, template, keys) {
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
    DisposableEffect(player) { onDispose { player.stop() } }
    var t by remember { mutableDoubleStateOf(0.0) }
    LaunchedEffect(data) {
        val d = data ?: return@LaunchedEffect
        val total = d.timeline.totalMs
        val music = try {
            sound(total)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            app.log("Mẫu video: nhạc xem trước lỗi ${e.javaClass.simpleName}")
            null
        }
        if (music != null) player.play(music.first, music.second)
        var start = withFrameMillis { it }
        while (true) {
            val now = withFrameMillis { it }
            var at = now - start
            if (at >= total) {
                if (music != null && !player.interrupted) {
                    if (player.positionMs != null) player.seek(music.second) else player.play(music.first, music.second)
                }
                start = withFrameMillis { it }
                at = 0
            }
            // Hình chạy theo đồng hồ, chỉnh lại khi lệch nhạc. Ngay sau khi tua thì vị trí nhạc còn cũ, chưa tin được.
            if (music != null && at > 500) {
                val heard = player.positionMs?.let { it - music.second }
                if (heard != null && heard in 0 until total && abs(heard - at) > 60) {
                    start = now - heard
                    at = heard
                }
            }
            t = at.toDouble()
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
private fun PreviewCanvas(d: PreviewPainter, tMs: Double) {
    Canvas(Modifier.fillMaxSize()) {
        drawIntoCanvas { d.draw(it.nativeCanvas, size.width, size.height, tMs) }
    }
}
