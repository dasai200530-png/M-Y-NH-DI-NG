package com.tetherlut.app.film

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.tetherlut.edit.film.FilmClip
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Đọc thông tin và hình của clip người dùng chọn; không sao chép tệp. */
open class FilmProbe(private val context: Context, private val log: (String) -> Unit) {
    /** null khi tệp không đọc được như một video. */
    open suspend fun open(uri: Uri): FilmClip? = withContext(Dispatchers.IO) {
        // Giữ quyền đọc sau khi mở lại app; nguồn nào không cho thì clip chỉ dùng được trong lần này.
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            fun number(key: Int) = retriever.extractMetadata(key)?.toLongOrNull()
            val ms = number(MediaMetadataRetriever.METADATA_KEY_DURATION) ?: 0
            val w = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toInt() ?: 0
            val h = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toInt() ?: 0
            if (ms <= 0 || w <= 0 || h <= 0) return@withContext null
            val turned = (number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) ?: 0) % 180 != 0L
            val track = trackOf(uri)
            FilmClip(
                id = UUID.randomUUID().toString(),
                uri = uri.toString(),
                name = nameOf(uri) ?: "Clip",
                durationMs = ms,
                width = if (turned) h else w,
                height = if (turned) w else h,
                hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != null,
                hdr = track.hdr,
                fps = track.fps,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("Phim: không đọc được clip: ${e.javaClass.simpleName}")
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private class Track(val fps: Float?, val hdr: Boolean)

    private fun trackOf(uri: Uri): Track {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            val f = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
                .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true } ?: return Track(null, false)
            val fps = if (f.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                // Tùy máy và tệp, giá trị này là số nguyên hoặc số thực.
                runCatching { f.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() }
                    .recoverCatching { f.getFloat(MediaFormat.KEY_FRAME_RATE) }.getOrNull()?.takeIf { it in 1f..1000f }
            } else {
                null
            }
            val transfer = if (f.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) f.getInteger(MediaFormat.KEY_COLOR_TRANSFER) else 0
            Track(fps, transfer == MediaFormat.COLOR_TRANSFER_HLG || transfer == MediaFormat.COLOR_TRANSFER_ST2084)
        } catch (e: Exception) {
            Track(null, false)
        } finally {
            extractor.release()
        }
    }

    private fun nameOf(uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (e: Exception) {
        null
    }

    /** Tệp gốc còn mở được không (thẻ nhớ đã rút, clip đã xóa thì không). */
    open suspend fun readable(clip: FilmClip): Boolean = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openFileDescriptor(Uri.parse(clip.uri), "r")?.use { true } ?: false
        } catch (e: Exception) {
            false
        }
    }

    /** Khung hình tại [ms] của tệp gốc, cạnh dài khoảng [edge] điểm ảnh, đúng chiều; null khi không đọc được. */
    open suspend fun frame(clip: FilmClip, ms: Long, edge: Int, exact: Boolean): Bitmap? = withContext(Dispatchers.IO) {
        val k = (edge.toFloat() / maxOf(clip.width, clip.height)).coerceAtMost(1f)
        val w = (clip.width * k).toInt().coerceAtLeast(2)
        val h = (clip.height * k).toInt().coerceAtLeast(2)
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, Uri.parse(clip.uri))
            val how = if (exact) MediaMetadataRetriever.OPTION_CLOSEST else MediaMetadataRetriever.OPTION_CLOSEST_SYNC
            // Khung cuối cùng thường không lấy được đúng vào mốc hết clip.
            val us = ms.coerceIn(0, (clip.durationMs - 60).coerceAtLeast(0)) * 1000
            retriever.getScaledFrameAtTime(us, how, w, h)
                ?: retriever.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, w, h)
        } catch (e: Exception) {
            log("Phim: không lấy được hình của clip: ${e.javaClass.simpleName}")
            null
        } finally {
            runCatching { retriever.release() }
        }
    }
}
