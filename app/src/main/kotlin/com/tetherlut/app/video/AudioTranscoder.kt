package com.tetherlut.app.video

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import com.tetherlut.edit.video.MusicPlan
import com.tetherlut.edit.video.MusicTrim
import com.tetherlut.edit.video.PcmShaper
import com.tetherlut.edit.video.VideoSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext

class AudioSample(val data: ByteArray, val ptsUs: Long, val flags: Int)

class EncodedAudio(val format: MediaFormat, val samples: List<AudioSample>)

object AudioTranscoder {
    private const val BAD_FILE = "Không đọc được file nhạc này – chọn file khác hoặc tạo không nhạc"
    private const val TOO_HIGH_RATE = "File nhạc có tần số lấy mẫu trên 48 kHz – chọn file khác"
    private const val MAX_RATE = 48_000
    private const val TIMEOUT_US = 10_000L
    private const val STALL_NS = 10_000_000_000L

    suspend fun transcode(file: File, plan: MusicPlan, log: (String) -> Unit): EncodedAudio =
        withContext(Dispatchers.IO) {
            val job = coroutineContext[Job]
            try {
                Session(file, plan, log, job).run()
            } catch (e: CancellationException) {
                throw e
            } catch (e: VideoError) {
                throw e
            } catch (e: Throwable) {
                log("Nhạc: lỗi ${e.javaClass.simpleName}")
                throw VideoError(BAD_FILE)
            }
        }

    private class Session(
        val file: File,
        val plan: MusicPlan,
        val log: (String) -> Unit,
        val job: Job?,
    ) {
        private var extractor: MediaExtractor? = null
        private var decoder: MediaCodec? = null
        private var encoder: MediaCodec? = null
        private var outFormat: MediaFormat? = null
        private val samples = ArrayList<AudioSample>()
        private val info = MediaCodec.BufferInfo()

        private var rate = 0
        private var channels = 0
        private var framesOut = 0L
        private var totalFrames = 0L
        private var encoderEosQueued = false
        private var encoderDone = false

        fun run(): EncodedAudio {
            try {
                return transcode()
            } finally {
                try { decoder?.stop() } catch (e: Throwable) { log("Nhạc: dừng decoder ${e.javaClass.simpleName}") }
                try { decoder?.release() } catch (e: Throwable) { log("Nhạc: thả decoder ${e.javaClass.simpleName}") }
                try { encoder?.stop() } catch (e: Throwable) { log("Nhạc: dừng encoder ${e.javaClass.simpleName}") }
                try { encoder?.release() } catch (e: Throwable) { log("Nhạc: thả encoder ${e.javaClass.simpleName}") }
                try { extractor?.release() } catch (e: Throwable) { log("Nhạc: thả extractor ${e.javaClass.simpleName}") }
            }
        }

        private fun transcode(): EncodedAudio {
            val ex = MediaExtractor()
            extractor = ex
            ex.setDataSource(file.path)
            var trackFormat: MediaFormat? = null
            var mime = ""
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val m = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (m.startsWith("audio/")) {
                    ex.selectTrack(i)
                    trackFormat = f
                    mime = m
                    break
                }
            }
            if (trackFormat == null) throw VideoError(BAD_FILE)
            ex.seekTo(plan.startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val dec = MediaCodec.createDecoderByType(mime)
            decoder = dec
            dec.configure(trackFormat, null, null, 0)
            dec.start()
            log("Nhạc: decoder ${dec.name}")

            var inputDone = false
            var decoderDone = false
            var stallStart = System.nanoTime()

            while (!decoderDone && !encoderEosQueued) {
                job?.ensureActive()
                if (!inputDone) {
                    val ii = dec.dequeueInputBuffer(0)
                    if (ii >= 0) {
                        val buf = dec.getInputBuffer(ii)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) {
                            dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            dec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val oi = dec.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        initFromDecoderFormat(dec.outputFormat)
                        stallStart = System.nanoTime()
                    }
                    oi >= 0 -> {
                        stallStart = System.nanoTime()
                        try {
                            if (encoder == null) initFromDecoderFormat(dec.outputFormat)
                            if (info.size > 0) handleDecoded(dec, oi)
                        } finally {
                            dec.releaseOutputBuffer(oi, false)
                        }
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) decoderDone = true
                        if (framesOut >= totalFrames) break
                    }
                    else -> if (System.nanoTime() - stallStart > STALL_NS) error("decoder stall")
                }
            }
            if (encoder == null) throw VideoError(BAD_FILE)

            queueEos()
            val enc = encoder!!
            var drainStart = System.nanoTime()
            while (!encoderDone) {
                job?.ensureActive()
                val before = samples.size
                drainEncoder(enc, TIMEOUT_US)
                if (samples.size != before) drainStart = System.nanoTime()
                if (System.nanoTime() - drainStart > STALL_NS) error("encoder stall")
            }

            val format = outFormat
            if (format == null || samples.isEmpty()) throw VideoError(BAD_FILE)
            log("Nhạc: ${samples.size} mẫu AAC, ${rate} Hz, $channels kênh")
            return EncodedAudio(format, samples)
        }

        private fun initFromDecoderFormat(f: MediaFormat) {
            if (encoder != null) return
            if (f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                f.getInteger(MediaFormat.KEY_PCM_ENCODING) != AudioFormat.ENCODING_PCM_16BIT
            ) {
                throw VideoError(BAD_FILE)
            }
            rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            if (rate > MAX_RATE) throw VideoError(TOO_HIGH_RATE)
            if (rate <= 0 || channels <= 0) throw VideoError(BAD_FILE)
            totalFrames = plan.totalFrames(rate)
            if (totalFrames <= 0) throw VideoError(BAD_FILE)

            val outCh = PcmShaper.outChannels(channels)
            val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, outCh).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, VideoSpec.AUDIO_BITRATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 65_536)
            }
            val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder = enc
            enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            enc.start()
            log("Nhạc: encoder ${enc.name}")
        }

        private fun handleDecoded(dec: MediaCodec, index: Int) {
            val bb = dec.getOutputBuffer(index)!!
            bb.position(info.offset)
            bb.limit(info.offset + info.size)
            val frames = info.size / (2 * channels)
            if (frames <= 0) return
            val pcm = ShortArray(frames * channels)
            bb.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm)
            val keep = MusicTrim.keep(info.presentationTimeUs, frames, rate, plan, framesOut)
            if (keep.isEmpty()) return
            val shaped = PcmShaper.shape(pcm, keep, channels, framesOut, rate, plan)
            queuePcm(shaped)
        }

        private fun queuePcm(shaped: ShortArray) {
            val enc = encoder!!
            val outCh = PcmShaper.outChannels(channels)
            val totalFramesIn = shaped.size / outCh
            var done = 0
            var waitStart = System.nanoTime()
            while (done < totalFramesIn) {
                job?.ensureActive()
                val ii = enc.dequeueInputBuffer(TIMEOUT_US)
                if (ii < 0) {
                    drainEncoder(enc)
                    if (System.nanoTime() - waitStart > STALL_NS) error("encoder input stall")
                    continue
                }
                waitStart = System.nanoTime()
                val buf = enc.getInputBuffer(ii)!!
                buf.clear()
                val n = minOf(totalFramesIn - done, buf.capacity() / (2 * outCh))
                buf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(shaped, done * outCh, n * outCh)
                val pts = framesOut * 1_000_000L / rate
                enc.queueInputBuffer(ii, 0, n * outCh * 2, pts, 0)
                framesOut += n
                done += n
            }
            drainEncoder(enc)
        }

        private fun queueEos() {
            val enc = encoder!!
            var waitStart = System.nanoTime()
            while (true) {
                job?.ensureActive()
                val ii = enc.dequeueInputBuffer(TIMEOUT_US)
                if (ii >= 0) {
                    val pts = framesOut * 1_000_000L / rate
                    enc.queueInputBuffer(ii, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    encoderEosQueued = true
                    return
                }
                drainEncoder(enc)
                if (System.nanoTime() - waitStart > STALL_NS) error("encoder eos stall")
            }
        }

        /** Lấy mọi đầu ra đang có của encoder; trả về khi hết hoặc khi gặp EOS. */
        private fun drainEncoder(enc: MediaCodec, timeoutUs: Long = 0) {
            val bi = MediaCodec.BufferInfo()
            while (!encoderDone) {
                val oi = enc.dequeueOutputBuffer(bi, timeoutUs)
                when {
                    oi == MediaCodec.INFO_TRY_AGAIN_LATER -> return
                    oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> outFormat = enc.outputFormat
                    oi >= 0 -> {
                        try {
                            val isConfig = bi.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                            if (!isConfig && bi.size > 0) {
                                val ob = enc.getOutputBuffer(oi)!!
                                ob.position(bi.offset)
                                ob.limit(bi.offset + bi.size)
                                val bytes = ByteArray(bi.size)
                                ob.get(bytes)
                                val flags = bi.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv()
                                samples.add(AudioSample(bytes, bi.presentationTimeUs, flags))
                            }
                        } finally {
                            enc.releaseOutputBuffer(oi, false)
                        }
                        if (bi.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) encoderDone = true
                    }
                }
            }
        }
    }
}

object MusicProbe {
    /** Thời lượng nhạc (µs) hoặc null nếu không đọc được. */
    suspend fun durationUs(file: File): Long? = withContext(Dispatchers.IO) {
        var fromTrack: Long? = null
        val ex = MediaExtractor()
        try {
            ex.setDataSource(file.path)
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val m = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (m.startsWith("audio/") && f.containsKey(MediaFormat.KEY_DURATION)) {
                    fromTrack = f.getLong(MediaFormat.KEY_DURATION)
                    break
                }
            }
        } catch (e: Throwable) {
            fromTrack = null
        } finally {
            try { ex.release() } catch (_: Throwable) {}
        }
        if (fromTrack != null && fromTrack > 0) return@withContext fromTrack

        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(file.path)
            val ms = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            if (ms != null && ms > 0) ms * 1000L else null
        } catch (e: Throwable) {
            null
        } finally {
            try { mmr.release() } catch (_: Throwable) {}
        }
    }
}
