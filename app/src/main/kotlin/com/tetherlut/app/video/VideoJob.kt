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
import java.io.File
import java.util.UUID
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
        val sources = VideoPicks.resolve(session, req.keys)
        VideoDuration.countProblem(sources.size)?.let { throw VideoError(it) }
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
        log("Dựng video: bắt đầu, ${sources.size} mục, ${req.totalMs} ms, kiểu ${req.style.name}, yêu cầu ${size.width}x${size.height}")

        // Nhạc trước: file hỏng thì dừng sớm, chưa tốn thời gian chuẩn bị ảnh.
        val audio = req.music?.let { m ->
            MusicPlan.problem(m.durationUs)?.let { throw VideoError(it) }
            val plan = MusicPlan.of(m.durationUs, m.startUs, req.totalMs * 1000L)
            AudioTranscoder.transcode(m.file, plan, log)
        }

        // Chuẩn bị từng ảnh.
        val modes = ArrayList<FitMode>()
        var failed = 0
        progress(VideoProgress.Preparing(0, sources.size))
        for ((i, src) in sources.withIndex()) {
            currentCoroutineContext().ensureActive()
            try {
                val mode = prepareItem(session, src, File(jobDir, "item_${modes.size}.jpg"))
                modes.add(mode)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed++
                log("Dựng video: bỏ qua mục ${i + 1}: ${e.javaClass.simpleName}")
            } catch (e: OutOfMemoryError) {
                failed++
                log("Dựng video: bỏ qua mục ${i + 1}: hết bộ nhớ")
            }
            progress(VideoProgress.Preparing(i + 1, sources.size))
        }
        VideoJobLogic.afterPrepare(sources.size, failed)?.let { throw VideoError(it) }
        log("Dựng video: đã chuẩn bị ${modes.size} mục, lỗi $failed")

        val timeline = VideoTimeline(req.totalMs, req.style, modes)
        val overlay = if (req.withLogo) buildLogoOverlay() else null
        val out = File(jobDir, "out.mp4")
        try {
            progress(VideoProgress.Encoding(0f))
            val loader = ItemLoader { index ->
                withContext(Dispatchers.IO) {
                    BitmapFactory.decodeFile(File(jobDir, "item_$index.jpg").path, argbOptions())
                        ?: throw VideoError("Không đọc được ảnh đã chuẩn bị")
                }
            }
            val used = VideoEncoder(log).encode(timeline, size, loader, overlay, audio, out) { done, total ->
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
                    "video/mp4", req.totalMs.toLong(),
                )
            }
            val clip = VideoClip(
                id = UUID.randomUUID().toString(),
                createdAtMs = now,
                fileName = name,
                durationMs = req.totalMs,
                style = req.style,
                itemKeys = req.keys.filter { k -> sources.any { it.key == k } },
                withMusic = req.music != null,
                withLogo = overlay != null,
                saved = SavedInfo(uri.toString(), "", now),
            )
            app.repository.update(req.sessionId) { SessionOps.addVideo(it, clip) }
            log("Dựng video: đã lưu")
            VideoState.Done(req.sessionId, clip, req.keys.size - modes.size)
        }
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
