package com.tetherlut.app.video

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.core.content.ContextCompat
import android.graphics.BitmapFactory
import com.tetherlut.app.TetherApp
import com.tetherlut.app.logo.LogoPainter
import com.tetherlut.app.media.ExportGate
import com.tetherlut.app.media.ExportNaming
import com.tetherlut.app.media.ImageLoader
import com.tetherlut.app.media.MediaStoreWriter
import com.tetherlut.edit.music.Songs
import com.tetherlut.edit.session.SavedInfo
import com.tetherlut.edit.session.SessionOps
import com.tetherlut.edit.session.VideoClip
import com.tetherlut.edit.video.FitMode
import com.tetherlut.edit.video.FramePlacement
import com.tetherlut.edit.video.MusicPlan
import com.tetherlut.edit.video.VideoDuration
import com.tetherlut.edit.video.VideoPicks
import com.tetherlut.edit.video.VideoSource
import com.tetherlut.edit.video.VideoSpec
import com.tetherlut.edit.video.VideoTimeline
import com.tetherlut.edit.video.template.TemplateRules
import com.tetherlut.edit.video.template.VideoTemplate
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Một lần dựng: kiểm tra, nhạc, chuẩn bị ảnh, mã hóa, lưu vào thư viện và vào Buổi. Không chạm Main. */
class VideoJob(private val app: TetherApp) {
    suspend fun run(req: VideoRequest, jobDir: File, progress: (VideoProgress) -> Unit): VideoState.Done {
        val log = app::log
        val session = app.repository.observe(req.sessionId).value ?: throw VideoError("Không tìm thấy buổi này")
        val template = req.templateId?.let { id ->
            val saved = app.videoTemplates.get(id) ?: throw VideoError("Không tìm thấy mẫu video")
            val worded = TemplateRules.withTexts(saved, req.texts)
            req.beat?.let { TemplateRules.onBeat(worded, it) } ?: worded
        }
        val resolved = VideoPicks.resolve(session, req.keys)
        val sources = if (template != null) resolved.take(template.slots.size) else resolved
        if (template == null) {
            VideoDuration.countProblem(sources.size)?.let { throw VideoError(it) }
        } else {
            TemplateRules.problem(TemplateRules.plan(template, sources.size))?.let { throw VideoError(it) }
        }
        VideoJobLogic.spaceProblem(app.cacheDir.usableSpace, req.totalMs)?.let { throw VideoError(it) }
        // API 28: ghi vào Movies cần WRITE_EXTERNAL_STORAGE; báo sớm, đừng dựng xong mới lỗi.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(app, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            throw VideoError(
                "Chưa được cấp quyền ghi vào bộ nhớ để lưu video. Vào Cài đặt của điện thoại > Ứng dụng > TetherLUT > " +
                    "Quyền > Bộ nhớ, chọn Cho phép, rồi tạo video lại.",
            )
        }
        val size = VideoCodecSupport.chooseSize() ?: throw VideoError("Máy không hỗ trợ dựng video H.264 dọc")
        val kind = template?.let { "mẫu ${it.id}" } ?: "kiểu ${req.style.name}"
        log("Dựng video: bắt đầu, ${sources.size} mục, $kind, yêu cầu ${size.width}x${size.height}")

        // Kiểu tự động: nhạc trước, file hỏng thì dừng sớm. Mẫu: chỉ biết độ dài sau khi chuẩn bị xong.
        val earlyAudio = if (template == null) music(req, null, jobDir, 0, req.totalMs) else null

        // Chuẩn bị từng ảnh.
        val modes = ArrayList<FitMode>()
        val photoIndexOf = ArrayList<Int>() // ảnh đã chuẩn bị thứ k là mục thứ mấy khách chọn
        var failed = 0
        val steps = sources.size + if (template != null) 2 else 0
        progress(VideoProgress.Preparing(0, steps))
        for ((i, src) in sources.withIndex()) {
            currentCoroutineContext().ensureActive()
            try {
                val mode = prepareItem(session, src, File(jobDir, "photo_${modes.size}.jpg"))
                modes.add(mode)
                photoIndexOf.add(i)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed++
                log("Dựng video: bỏ qua mục ${i + 1}: ${e.javaClass.simpleName}")
            } catch (e: OutOfMemoryError) {
                failed++
                log("Dựng video: bỏ qua mục ${i + 1}: hết bộ nhớ")
            }
            progress(VideoProgress.Preparing(i + 1, steps))
        }
        if (template == null) {
            VideoJobLogic.afterPrepare(sources.size, failed)?.let { throw VideoError(it) }
        } else if (modes.isEmpty()) {
            throw VideoError("Không chuẩn bị được ảnh nào")
        }
        log("Dựng video: đã chuẩn bị ${modes.size} mục, lỗi $failed")

        var introFrames = 0
        var outroFrames = 0
        val timeline: VideoTimeline
        if (template != null) {
            app.videoTemplates.asset(template, template.intro)?.let { introFrames = ClipFrames.extract(it, jobDir, "intro", log) }
            progress(VideoProgress.Preparing(sources.size + 1, steps))
            app.videoTemplates.asset(template, template.outro)?.let { outroFrames = ClipFrames.extract(it, jobDir, "outro", log) }
            progress(VideoProgress.Preparing(steps, steps))
            val plan = TemplateRules.plan(template, modes.size)
            timeline = TemplateRules.timeline(template, plan, modes, introFrames, outroFrames)
            // Lớp phủ từng ô (PNG + chữ), lưu PNG để encoder đọc lần lượt, không giữ cả loạt trong RAM.
            for ((k, slot) in plan.slots.withIndex()) {
                currentCoroutineContext().ensureActive()
                val png = app.videoTemplates.asset(template, slot.overlay)
                withContext(Dispatchers.IO) {
                    TemplateOverlays.forSlot(png)?.let { savePng(it, File(jobDir, "overlay_$k.png")) }
                    TemplateOverlays.text(slot, template)?.let { savePng(it, File(jobDir, "text_$k.png")) }
                }
            }
            log("Dựng video: mẫu ${plan.slots.size} ô, intro $introFrames khung, outro $outroFrames khung, ${timeline.totalMs} ms")
        } else {
            timeline = VideoTimeline(req.totalMs, req.style, modes)
        }
        val totalMs = timeline.totalMs
        val audio = if (template == null) {
            earlyAudio
        } else {
            music(req, template, jobDir, introFrames * 1000 / VideoSpec.FPS, totalMs)
        }

        val logo = if (req.withLogo) buildLogoOverlay() else null
        val hasLogo = logo != null
        val overlay = if (template != null) {
            try {
                val framePng = app.videoTemplates.asset(template, template.frame)
                withContext(Dispatchers.IO) { TemplateOverlays.frame(template.frameStyle, framePng, logo) }
            } finally {
                logo?.recycle()
            }
        } else {
            logo
        }
        val out = File(jobDir, "out.mp4")
        try {
            progress(VideoProgress.Encoding(0f))
            val photoCount = modes.size
            fun fileOf(index: Int): File = when {
                index < introFrames -> File(jobDir, "intro_$index.jpg")
                index < introFrames + photoCount -> File(jobDir, "photo_${index - introFrames}.jpg")
                else -> File(jobDir, "outro_${index - introFrames - photoCount}.jpg")
            }
            val loader = ItemLoader { index ->
                withContext(Dispatchers.IO) {
                    BitmapFactory.decodeFile(fileOf(index).path, argbOptions())
                        ?: throw VideoError("Không đọc được ảnh đã chuẩn bị")
                }
            }
            fun layerOf(prefix: String) = OverlayLoader { index ->
                val k = index - introFrames
                if (k !in 0 until photoCount) return@OverlayLoader null
                withContext(Dispatchers.IO) {
                    File(jobDir, "${prefix}_$k.png").takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.path, argbOptions()) }
                }
            }
            val overlays = if (template != null) layerOf("overlay") else null
            val texts = if (template != null) layerOf("text") else null
            val used = VideoEncoder(log).encode(timeline, size, loader, overlay, audio, out, overlays, texts) { done, total ->
                progress(VideoProgress.Encoding(if (total <= 0) 0f else done.toFloat() / total))
            }
            log("Dựng video: đã mã hóa ${used.width}x${used.height}")
        } finally {
            overlay?.recycle()
        }

        // Từ đây không hủy giữa chừng: tránh mục lưu dở trong thư viện / Buổi.
        return withContext(NonCancellable) {
            progress(VideoProgress.Saving)
            val now = System.currentTimeMillis()
            val name = ExportNaming.videoFileName(session.name, now)
            val uri = withContext(Dispatchers.IO) {
                MediaStoreWriter.write(
                    app.contentResolver, out, name, ExportNaming.videoRelativePath(session.name), now, null, log,
                    "video/mp4", totalMs.toLong(),
                )
            }
            val usedKeys = photoIndexOf.map { sources[it].key }
            val clip = VideoClip(
                id = UUID.randomUUID().toString(),
                createdAtMs = now,
                fileName = name,
                durationMs = totalMs,
                style = req.style,
                itemKeys = req.keys.filter { k -> k in usedKeys },
                withMusic = audio != null,
                withLogo = req.withLogo && (template == null || hasLogo),
                saved = SavedInfo(uri.toString(), "", now),
                templateName = template?.name,
            )
            app.repository.update(req.sessionId) { SessionOps.addVideo(it, clip) }
            log("Dựng video: đã lưu")
            VideoState.Done(req.sessionId, clip, (if (template != null) sources.size else req.keys.size) - modes.size)
        }
    }

    private fun savePng(bitmap: Bitmap, to: File) = try {
        to.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    } finally {
        bitmap.recycle()
    }

    /**
     * Nhạc cho video dài [totalMs]: nhạc người dùng nạp, rồi bài có sẵn, rồi nhạc kèm mẫu. Có intro dài [introMs] thì
     * dời chỗ bắt đầu của nhạc để ảnh đầu tiên vẫn vào đúng phách.
     */
    private suspend fun music(req: VideoRequest, template: VideoTemplate?, jobDir: File, introMs: Int, totalMs: Int): EncodedAudio? {
        if (req.silent) return null
        req.music?.let { m ->
            val aligned = req.beat?.startFor(m.startUs / 1000.0, introMs.toDouble())?.let { (it * 1000).toLong().coerceAtLeast(0) }
            return encodeMusic(if (aligned != null && aligned < m.durationUs - 1_000_000) m.copy(startUs = aligned) else m, totalMs)
        }
        Songs.byId(req.track)?.let { song ->
            val startMs = song.barGrid.startFor(0.0, introMs.toDouble()).roundToInt().coerceAtLeast(0)
            val file = File(jobDir, "song.wav")
            // Video rất ngắn (một ô nửa giây) vẫn cần file nhạc trên một giây.
            val lengthMs = startMs + totalMs.coerceAtLeast(1000) + 200
            withContext(Dispatchers.Default) { song.wav(lengthMs) }.let { withContext(Dispatchers.IO) { file.writeBytes(it) } }
            return encodeMusic(MusicChoice(file, song.nameVi, lengthMs * 1000L, startMs * 1000L), totalMs)
        }
        return template?.let { templateMusic(it) }?.let { encodeMusic(it, totalMs) }
    }

    private suspend fun encodeMusic(m: MusicChoice, totalMs: Int): EncodedAudio {
        MusicPlan.problem(m.durationUs)?.let { throw VideoError(it) }
        val plan = MusicPlan.of(m.durationUs, m.startUs, totalMs * 1000L)
        return AudioTranscoder.transcode(m.file, plan, app::log)
    }

    /** Nhạc đi kèm mẫu, nếu có và đọc được. */
    private suspend fun templateMusic(t: VideoTemplate): MusicChoice? {
        val f = app.videoTemplates.asset(t, t.music) ?: return null
        val us = MusicProbe.durationUs(f) ?: return null
        return MusicChoice(f, t.musicName ?: f.name, us, 0)
    }

    private fun argbOptions() = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }

    /** Dựng một mục, ghép lên khung chuẩn bị và lưu JPEG q92; trả chế độ khớp khung. */
    private suspend fun prepareItem(
        session: com.tetherlut.edit.session.Session,
        src: VideoSource,
        dest: File,
    ): FitMode = ExportGate.mutex.withLock {
        val rendered: Bitmap = when (src) {
            is VideoSource.PhotoSrc -> {
                val photo = session.photos[src.photoId] ?: throw IllegalStateException("Không còn ảnh")
                val file = File(app.store.sessionDir(session.id), photo.file)
                val (w, h) = withContext(Dispatchers.IO) { ImageLoader.orientedSize(file) }
                    ?: throw IllegalStateException("Không đọc được ảnh")
                val edge = FramePlacement.renderLongEdge(w, h, FitMode.of(w, h, false))
                app.photoRenderer.render(session, src.photoId, edge)
            }
            is VideoSource.CollageSrc -> {
                val collage = session.collages.firstOrNull { it.id == src.collageId }
                    ?: throw IllegalStateException("Không còn ảnh ghép")
                app.collageExporter.renderForVideo(session, collage, VideoSpec.WIDTH)
            }
        }
        try {
            val mode = FitMode.of(rendered.width, rendered.height, src is VideoSource.CollageSrc)
            val composed = ItemComposer.compose(rendered, FramePlacement.place(rendered.width, rendered.height, mode))
            try {
                withContext(Dispatchers.IO) {
                    dest.outputStream().use { check(composed.compress(Bitmap.CompressFormat.JPEG, 92, it)) { "Nén JPEG thất bại" } }
                }
            } finally {
                composed.recycle()
            }
            mode
        } finally {
            rendered.recycle()
        }
    }

    /** Bitmap trong suốt cỡ khung video có logo ở vị trí cài đặt; null khi chưa có logo hoặc lỗi. */
    private suspend fun buildLogoOverlay(): Bitmap? {
        return try {
            val logo = withContext(Dispatchers.IO) { app.logos.load() } ?: return null
            val overlay = Bitmap.createBitmap(VideoSpec.WIDTH, VideoSpec.HEIGHT, Bitmap.Config.ARGB_8888)
            LogoPainter.draw(overlay, logo, app.settings.get().logo)
            overlay
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            app.log("Dựng video: không in được logo: ${e.javaClass.simpleName}")
            null
        }
    }
}
