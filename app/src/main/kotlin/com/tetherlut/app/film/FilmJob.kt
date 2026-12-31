package com.tetherlut.app.film

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.tetherlut.app.TetherApp
import com.tetherlut.app.beauty.MediaPipeSkinModels
import com.tetherlut.app.beauty.SkinModels
import com.tetherlut.app.media.ExportNaming
import com.tetherlut.app.media.MediaStoreWriter
import com.tetherlut.app.video.VideoCodecSupport
import com.tetherlut.app.video.VideoError
import com.tetherlut.app.video.VideoProgress
import com.tetherlut.app.video.VideoState
import com.tetherlut.edit.beauty.LiveSkin
import com.tetherlut.edit.film.FilmLook
import com.tetherlut.edit.film.FilmMusic
import com.tetherlut.edit.film.FilmProject
import com.tetherlut.edit.film.FilmRules
import com.tetherlut.edit.film.FilmStore
import com.tetherlut.edit.music.Songs
import com.tetherlut.edit.session.SavedInfo
import com.tetherlut.edit.session.SessionOps
import com.tetherlut.edit.session.VideoClip
import com.tetherlut.edit.video.VideoStyle
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/** Dựng một phim: kiểm tra, chuẩn bị nhạc và logo, để Media3 cắt ghép và mã hóa, rồi lưu vào thư viện và vào Buổi. */
class FilmJob(private val app: TetherApp) {
    private val probe = FilmProbe(app, app::log)

    suspend fun run(sessionId: String, p: FilmProject, jobDir: File, progress: (VideoProgress) -> Unit): VideoState.Done {
        val session = app.repository.observe(sessionId).value ?: throw VideoError("Không tìm thấy buổi này")
        FilmRules.problem(p)?.let { throw VideoError(it) }
        FilmRules.spaceProblem(app.cacheDir.usableSpace, p.totalMs)?.let { throw VideoError(it) }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            if (ContextCompat.checkSelfPermission(app, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                throw VideoError("Chưa được cấp quyền ghi vào bộ nhớ để lưu video. Cho phép quyền Bộ nhớ rồi tạo lại.")
            }
            if (p.clips.any { it.hdr }) throw VideoError("Điện thoại này chưa dựng được clip HDR. Quay lại ở chế độ thường (tắt HDR).")
        }
        val missing = p.clips.distinctBy { it.uri }.filterNot { probe.readable(it) }
        if (missing.isNotEmpty()) {
            throw VideoError("Không mở được ${missing.joinToString(", ") { it.name }}. Clip đã bị xóa hoặc thẻ nhớ đã rút ra.")
        }
        progress(VideoProgress.Encoding(0f, wholeJob = true))
        app.log("Phim: bắt đầu, ${p.clips.size} đoạn, ${p.totalMs / 1000}s, khung ${p.frame.labelVi}")

        val track = track(p.music, FilmStore(app.store.sessionDir(sessionId)), p.totalMs, jobDir)
        val params = FilmLook.params(p.look)
        val lut = params.lutId?.let { id ->
            withContext(Dispatchers.IO) { app.withLuts { it.get(id) } } ?: throw VideoError("LUT đang chọn đã bị xóa, chọn LUT khác")
        }
        val logo = if (p.withLogo) FilmLogo.layer(app, p.frame.w, p.frame.h) else null
        val out = File(jobDir, "film.mp4")
        val models = if (LiveSkin.wanted(params)) MediaPipeSkinModels(app, app::log) else null
        try {
            // Nạp trước khi mã hóa: lỗi thì báo ngay, và khung đầu của clip không phải chờ.
            models?.let { warm(it) }
            val beauty = models?.let { FilmEffect.Beauty(it, live = false, log = app::log) }
            val composition = FilmComposer.compose(p, track, beauty) { c ->
                FilmPaint(p.frame.w, p.frame.h, params, lut, p.fit, c.focusX, c.focusY, logo, c.id)
            }
            export(composition, out) { progress(VideoProgress.Encoding(it, wholeJob = true)) }
        } finally {
            if (models != null) withContext(NonCancellable + Dispatchers.Default) { models.release() }
        }
        app.log("Phim: đã mã hóa ${out.length() / 1_000_000} MB")

        // Từ đây không hủy giữa chừng: tránh mục lưu dở trong thư viện / Buổi.
        return withContext(NonCancellable) {
            progress(VideoProgress.Saving)
            val now = System.currentTimeMillis()
            val name = ExportNaming.videoFileName(session.name, now)
            val uri = withContext(Dispatchers.IO) {
                MediaStoreWriter.write(
                    app.contentResolver, out, name, ExportNaming.videoRelativePath(session.name), now, null, app::log,
                    "video/mp4", p.totalMs,
                )
            }
            val clip = VideoClip(
                id = UUID.randomUUID().toString(),
                createdAtMs = now,
                fileName = name,
                durationMs = p.totalMs.toInt(),
                style = VideoStyle.NHE_NHANG,
                itemKeys = emptyList(),
                withMusic = track != null,
                withLogo = logo != null,
                saved = SavedInfo(uri.toString(), "", now),
                templateName = "Phim ${p.clips.size} đoạn",
            )
            app.repository.update(sessionId) { SessionOps.addVideo(it, clip) }
            app.log("Phim: đã lưu")
            VideoState.Done(sessionId, clip, 0)
        }
    }

    private suspend fun warm(models: SkinModels) = withContext(Dispatchers.Default) {
        try {
            models.warm()
        } catch (e: Throwable) {
            app.log("Phim: không nạp được bộ nhận dạng da: ${e.javaClass.simpleName}")
            throw VideoError(FilmErrors.BEAUTY)
        }
    }

    private suspend fun track(m: FilmMusic?, store: FilmStore, totalMs: Long, jobDir: File): FilmTrack? {
        if (m == null) return null
        Songs.byId(m.track)?.let { song ->
            val ms = totalMs.coerceAtMost(SONG_MS).toInt()
            val file = File(jobDir, "song.wav")
            val wav = withContext(Dispatchers.Default) { song.wav(ms) }
            withContext(Dispatchers.IO) { file.writeBytes(wav) }
            return FilmTrack(file, ms.toLong(), 0, m.volume)
        }
        val file = store.musicFile(m) ?: throw VideoError("Không còn tệp nhạc đã chọn, nạp lại nhạc")
        return FilmTrack(file, m.fileMs, m.startMs, m.volume)
    }

    /** Transformer sống trọn trên luồng chính (nó tự có luồng riêng cho việc nặng); hủy coroutine là hủy luôn việc mã hóa. */
    @OptIn(UnstableApi::class)
    private suspend fun export(composition: Composition, out: File, onProgress: (Float) -> Unit) = withContext(Dispatchers.Main) {
        val done = CompletableDeferred<Unit>()
        val encoders = DefaultEncoderFactory.Builder(app)
            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(FilmRules.VIDEO_BITRATE).build())
            .build()
        val transformer = Transformer.Builder(app)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setPortraitEncodingEnabled(VideoCodecSupport.chooseSize() != null)
            .setEncoderFactory(encoders)
            .setAssetLoaderFactory(DefaultAssetLoaderFactory(app, FilmDecoders(app), Clock.DEFAULT))
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    done.complete(Unit)
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    done.completeExceptionally(VideoError(problem(exportException)))
                }
            })
            .build()
        try {
            transformer.start(composition, out.path)
            coroutineScope {
                val ticker = launch {
                    val holder = ProgressHolder()
                    while (true) {
                        delay(400)
                        if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress / 100f)
                    }
                }
                try {
                    done.await()
                } finally {
                    ticker.cancel()
                }
            }
        } catch (e: CancellationException) {
            transformer.cancel()
            throw e
        }
    }

    @OptIn(UnstableApi::class)
    private fun problem(e: ExportException): String {
        app.log("Phim: Media3 lỗi ${e.errorCodeName} (${e.cause?.javaClass?.simpleName})")
        if (generateSequence<Throwable>(e) { it.cause }.any { it is SkinFailure }) return FilmErrors.BEAUTY
        return FilmErrors.messageVi(e.errorCode)
    }

    private companion object {
        /** Bài có sẵn dài nhất chừng này; phim dài hơn thì phát lại. */
        const val SONG_MS = 180_000L
    }
}
