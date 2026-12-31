package com.tetherlut.app.video

import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaExtractor
import android.media.MediaFormat
import com.tetherlut.edit.video.FitMode
import com.tetherlut.edit.video.MusicPlan
import com.tetherlut.edit.video.VideoSpec
import com.tetherlut.edit.video.VideoStyle
import com.tetherlut.edit.video.VideoTimeline
import com.tetherlut.edit.video.WavWriter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Dựng thử video 2 giây (hai ảnh màu + tiếng bíp) rồi đọc lại để kiểm tra bộ mã hóa của máy. */
object VideoSelfCheck {
    /** true khi đang kiểm tra dựng video (Cài đặt): chặn "Tạo video" để hai bộ mã hóa không chạy cùng lúc. */
    val active = kotlinx.coroutines.flow.MutableStateFlow(false)

    suspend fun run(cacheDir: File, log: (String) -> Unit): String = withContext(Dispatchers.IO) {
        val dir = File(cacheDir, "video/selfcheck")
        val wav = File(dir, "tone.wav")
        val mp4 = File(dir, "check.mp4")
        try {
            dir.mkdirs()
            val size = VideoCodecSupport.chooseSize()
                ?: return@withContext "Dựng video lỗi: máy không hỗ trợ H.264 dọc"

            wav.writeBytes(WavWriter.sine(44100, 2, 2, 440))
            val musicUs = MusicProbe.durationUs(wav) ?: 2_000_000L
            val plan = MusicPlan.of(musicUs, 0L, 2_000_000L)
            val audio = AudioTranscoder.transcode(wav, plan, log)

            val timeline = VideoTimeline(2000, VideoStyle.NHE_NHANG, listOf(FitMode.COVER, FitMode.COVER))
            val loader = ItemLoader { index ->
                val bmp = Bitmap.createBitmap(VideoSpec.PREP_W, VideoSpec.PREP_H, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(if (index == 0) Color.RED else Color.BLUE)
                bmp
            }
            val used = VideoEncoder(log).encode(timeline, size, loader, null, audio, mp4) { _, _ -> }

            val result = verify(mp4, used.width, used.height)
            log("Tự kiểm dựng video: $result")
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: VideoError) {
            "Dựng video lỗi: ${e.messageVi}".also { log("Tự kiểm dựng video: ${e.javaClass.simpleName}") }
        } catch (e: Throwable) {
            log("Tự kiểm dựng video: ${e.javaClass.simpleName}")
            "Dựng video lỗi: ${e.javaClass.simpleName}"
        } finally {
            try { wav.delete() } catch (_: Throwable) {}
            try { mp4.delete() } catch (_: Throwable) {}
        }
    }

    private fun verify(file: File, width: Int, height: Int): String {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(file.path)
            var videoSize: Pair<Int, Int>? = null
            var durationUs = 0L
            var hasAudio = false
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime == MediaFormat.MIMETYPE_VIDEO_AVC) {
                    videoSize = f.getInteger(MediaFormat.KEY_WIDTH) to f.getInteger(MediaFormat.KEY_HEIGHT)
                    if (f.containsKey(MediaFormat.KEY_DURATION)) durationUs = f.getLong(MediaFormat.KEY_DURATION)
                } else if (mime == MediaFormat.MIMETYPE_AUDIO_AAC) {
                    hasAudio = true
                }
            }
            if (videoSize == null) return "Dựng video lỗi: thiếu track H.264"
            if (videoSize.first != width || videoSize.second != height) {
                return "Dựng video lỗi: kích thước ${videoSize.first}×${videoSize.second}"
            }
            if (!hasAudio) return "Dựng video lỗi: thiếu track âm thanh"
            if (durationUs < 1_900_000L || durationUs > 2_100_000L) {
                return "Dựng video lỗi: độ dài ${durationUs / 1000} ms"
            }
            return "Dựng video: OK (${width}×${height})"
        } finally {
            try { ex.release() } catch (_: Throwable) {}
        }
    }
}
