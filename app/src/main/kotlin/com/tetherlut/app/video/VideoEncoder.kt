package com.tetherlut.app.video

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.view.Surface
import com.tetherlut.edit.video.ItemResidency
import com.tetherlut.edit.video.MuxInterleave
import com.tetherlut.edit.video.VideoSize
import com.tetherlut.edit.video.VideoSpec
import com.tetherlut.edit.video.VideoTimeline
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import kotlin.coroutines.coroutineContext

/** Ảnh đã chuẩn bị PREP_W×PREP_H ARGB_8888; encoder sẽ recycle sau khi upload. */
fun interface ItemLoader {
    suspend fun load(index: Int): Bitmap
}

/** Lớp phủ của mục (null = không có); encoder recycle sau khi upload. */
fun interface OverlayLoader {
    suspend fun load(index: Int): Bitmap?
}

class VideoEncoder(private val log: (String) -> Unit) {
    private companion object {
        val FALLBACK = VideoSize(720, 1280)
    }

    suspend fun encode(
        timeline: VideoTimeline,
        size: VideoSize,
        loader: ItemLoader,
        logoOverlay: Bitmap?,
        audio: EncodedAudio?,
        out: File,
        overlays: OverlayLoader? = null,
        texts: OverlayLoader? = null,
        onProgress: (framesDone: Int, frameCount: Int) -> Unit,
    ): VideoSize { // kích thước thực dùng (có thể là 720×1280 nếu 1080×1920 bị từ chối)
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        try {
            return withContext(dispatcher) {
                run(timeline, size, loader, logoOverlay, audio, out, overlays, texts, onProgress)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: VideoError) {
            throw e
        } catch (e: Throwable) {
            log("Dựng video: lỗi ${e.javaClass.simpleName}")
            throw VideoError("Không dựng được video (lỗi bộ mã hóa) – xem log")
        } finally {
            dispatcher.close()
        }
    }

    private suspend fun run(
        timeline: VideoTimeline,
        size: VideoSize,
        loader: ItemLoader,
        logoOverlay: Bitmap?,
        audio: EncodedAudio?,
        out: File,
        overlays: OverlayLoader?,
        texts: OverlayLoader?,
        onProgress: (Int, Int) -> Unit,
    ) = coroutineScope {
        val s = Session(audio, out)
        var ok = false
        var usedSize: VideoSize = size
        val pending = HashMap<Int, Deferred<Bitmap>>()
        try {
            val candidates = if (size.width > FALLBACK.width) listOf(size, FALLBACK) else listOf(size)
            var opened: VideoSize? = null
            for (cand in candidates) {
                if (s.openCodec(cand, log)) {
                    opened = cand
                    break
                }
            }
            if (opened == null) throw VideoError("Máy không hỗ trợ dựng video H.264 dọc")
            val size = opened
            usedSize = size
            val codec = s.codec!!
            val input = s.input!!
            log("Dựng video: ${codec.name} ${size.width}x${size.height}, ${timeline.frameCount} khung, " +
                (if (audio != null) "có nhạc" else "không nhạc"))

            val egl = EglEncoderSurface(input)
            s.egl = egl
            egl.makeCurrent()
            val renderer = GlFrameRenderer(size.width, size.height)
            s.renderer = renderer
            renderer.setLogo(logoOverlay)
            s.muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val resident = HashSet<Int>()
            val itemCount = timeline.items.size
            for (k in 0 until timeline.frameCount) {
                coroutineContext.ensureActive()
                s.drain(eos = false) // giữ đầu ra chảy để eglSwapBuffers không bị chặn

                val t = timeline.timeMsOf(k)
                val plan = ItemResidency.plan(timeline.liveItems(t), resident, itemCount)
                for (i in plan.upload) {
                    val bmp = (pending.remove(i) ?: async(Dispatchers.IO) { loader.load(i) }).await()
                    try {
                        renderer.upload(i, bmp)
                    } finally {
                        bmp.recycle()
                    }
                    for ((source, isText) in listOf(overlays to false, texts to true)) {
                        val layer = source?.load(i) ?: continue
                        try {
                            if (isText) renderer.uploadText(i, layer) else renderer.uploadOverlay(i, layer)
                        } finally {
                            layer.recycle()
                        }
                    }
                    resident.add(i)
                }
                for (i in plan.drop) {
                    renderer.drop(i)
                    resident.remove(i)
                }
                val next = plan.prefetch
                if (next != null && next !in pending) {
                    pending[next] = async(Dispatchers.IO) { loader.load(next) }
                }

                renderer.draw(timeline.frameAt(t))
                egl.setPresentationTimeNs(timeline.ptsUs(k) * 1000)
                check(egl.swapBuffers()) { "eglSwapBuffers" }
                onProgress(k + 1, timeline.frameCount)
            }
            codec.signalEndOfInputStream() // input là Surface: không queueInputBuffer(EOS)
            s.drain(eos = true, log = log)
            s.writeAudioUpTo(Long.MAX_VALUE)
            check(s.muxerStarted) { "muxer chưa chạy" }
            s.muxer!!.stop()
            s.muxerStarted = false
            ok = true
            log("Dựng video: xong ${out.length()} byte")
        } finally {
            for (d in pending.values) d.cancel()
            s.releaseAll(log)
            if (!ok) {
                try { out.delete() } catch (e: Throwable) { log("Dựng video: xóa file ${e.javaClass.simpleName}") }
            }
        }
        usedSize
    }

    private class Session(val audio: EncodedAudio?, val out: File) {
        var codec: MediaCodec? = null
        var input: Surface? = null
        var egl: EglEncoderSurface? = null
        var renderer: GlFrameRenderer? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        private var videoTrack = -1
        private var audioTrack = -1
        private var audioIdx = 0
        private val info = MediaCodec.BufferInfo()
        private val audioInfo = MediaCodec.BufferInfo()
        private val audioPts: LongArray =
            audio?.samples?.let { list -> LongArray(list.size) { list[it].ptsUs } } ?: LongArray(0)

        /** Chọn đúng bộ mã hóa hỗ trợ định dạng này, configure → createInputSurface → start. */
        fun openCodec(size: VideoSize, log: (String) -> Unit): Boolean {
            var c: MediaCodec? = null
            var surface: Surface? = null
            try {
                val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, size.width, size.height).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                    setInteger(MediaFormat.KEY_BIT_RATE, VideoSpec.VIDEO_BITRATE)
                    setInteger(MediaFormat.KEY_FRAME_RATE, VideoSpec.FPS)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, VideoSpec.I_FRAME_INTERVAL_S)
                }
                val name = MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(fmt)
                if (name == null) {
                    log("Dựng video: không có bộ mã hóa cho ${size.width}x${size.height}")
                    return false
                }
                c = MediaCodec.createByCodecName(name)
                c.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                surface = c.createInputSurface() // sau configure(), trước start()
                c.start()
                codec = c
                input = surface
                return true
            } catch (e: Throwable) {
                log("Dựng video: mở codec ${size.width}x${size.height} lỗi ${e.javaClass.simpleName}")
                try { c?.release() } catch (_: Throwable) {}
                try { surface?.release() } catch (_: Throwable) {}
                return false
            }
        }

        fun drain(eos: Boolean, log: (String) -> Unit = {}) {
            val codec = codec!!
            var lastOutput = System.nanoTime()
            while (true) {
                val i = codec.dequeueOutputBuffer(info, if (eos) 10_000 else 0)
                when {
                    i == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (!eos) return
                        if (System.nanoTime() - lastOutput >= 5_000_000_000L) {
                            log("Dựng video: hết chờ EOS, hoàn tất file với dữ liệu đã có")
                            return
                        }
                    }
                    i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        check(!muxerStarted) { "format đổi sau khi muxer chạy" }
                        val m = muxer!!
                        videoTrack = m.addTrack(codec.outputFormat)
                        audioTrack = audio?.let { m.addTrack(it.format) } ?: -1
                        m.start()
                        muxerStarted = true
                        lastOutput = System.nanoTime()
                    }
                    i >= 0 -> {
                        try {
                            if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                                check(muxerStarted) { "có dữ liệu trước khi muxer chạy" }
                                val buf = codec.getOutputBuffer(i)!!
                                buf.position(info.offset)
                                buf.limit(info.offset + info.size)
                                writeAudioUpTo(info.presentationTimeUs)
                                muxer!!.writeSampleData(videoTrack, buf, info)
                            }
                        } finally {
                            codec.releaseOutputBuffer(i, false)
                        }
                        lastOutput = System.nanoTime()
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                }
            }
        }

        fun writeAudioUpTo(videoPtsUs: Long) {
            val a = audio ?: return
            if (!muxerStarted) return
            val end = MuxInterleave.nextBatchEnd(audioPts, audioIdx, videoPtsUs)
            for (n in audioIdx until end) {
                val sample = a.samples[n]
                audioInfo.set(0, sample.data.size, sample.ptsUs, sample.flags)
                muxer!!.writeSampleData(audioTrack, ByteBuffer.wrap(sample.data), audioInfo)
            }
            audioIdx = end
        }

        fun releaseAll(log: (String) -> Unit) {
            try { codec?.stop() } catch (e: Throwable) { log("Dựng video: dừng codec ${e.javaClass.simpleName}") }
            try { codec?.release() } catch (e: Throwable) { log("Dựng video: thả codec ${e.javaClass.simpleName}") }
            try { renderer?.release() } catch (e: Throwable) { log("Dựng video: thả GL ${e.javaClass.simpleName}") }
            try { egl?.release() } catch (e: Throwable) { log("Dựng video: thả EGL ${e.javaClass.simpleName}") }
            try { input?.release() } catch (e: Throwable) { log("Dựng video: thả surface ${e.javaClass.simpleName}") }
            try { muxer?.release() } catch (e: Throwable) { log("Dựng video: thả muxer ${e.javaClass.simpleName}") }
        }
    }
}
