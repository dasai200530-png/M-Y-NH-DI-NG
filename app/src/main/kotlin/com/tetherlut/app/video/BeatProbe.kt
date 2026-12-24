package com.tetherlut.app.video

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.tetherlut.edit.music.BeatFinder
import com.tetherlut.edit.music.BeatGrid
import java.io.File
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Dò phách của file nhạc người dùng nạp, chỉ nghe đoạn sẽ dùng. */
object BeatProbe {
    private const val LISTEN_US = 40_000_000L
    private const val TIMEOUT_US = 10_000L
    private const val STALL_NS = 5_000_000_000L

    /** Lưới phách tính từ đầu file; null khi không đọc được hoặc nhạc không có phách đều. */
    suspend fun find(file: File, startUs: Long, log: (String) -> Unit): BeatGrid? = withContext(Dispatchers.IO) {
        try {
            val pcm = decode(file, startUs) ?: return@withContext null
            val grid = withContext(Dispatchers.Default) { BeatFinder.find(pcm.samples, pcm.rate) }
            log("Nhạc: dò phách ${grid?.let { "%.1f BPM".format(java.util.Locale.US, it.bpm) } ?: "không rõ"}")
            grid?.let { it.copy(offsetMs = (pcm.startUs / 1000.0 + it.offsetMs) % it.periodMs) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("Nhạc: dò phách lỗi ${e.javaClass.simpleName}")
            null
        }
    }

    private class Pcm(val samples: FloatArray, val rate: Int, val startUs: Long)

    /** Giải mã một kênh, giảm còn khoảng 22 kHz cho nhẹ. */
    private suspend fun decode(file: File, startUs: Long): Pcm? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.path)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            val format = extractor.getTrackFormat(track)
            extractor.selectTrack(track)
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val dec = MediaCodec.createDecoderByType(checkNotNull(format.getString(MediaFormat.KEY_MIME)))
            codec = dec
            dec.configure(format, null, null, 0)
            dec.start()

            val info = MediaCodec.BufferInfo()
            var samples = FloatArray(1 shl 20)
            var n = 0
            var firstUs = -1L
            var rate = 0
            var channels = 0
            var step = 1
            // Mẫu dở dang giữa hai lần đọc khi gộp [step] mẫu làm một.
            var acc = 0f
            var held = 0
            var inputDone = false
            var alive = System.nanoTime()
            while (System.nanoTime() - alive < STALL_NS) {
                coroutineContext.ensureActive()
                if (!inputDone) {
                    val i = dec.dequeueInputBuffer(0)
                    if (i >= 0) {
                        val size = extractor.readSampleData(checkNotNull(dec.getInputBuffer(i)), 0)
                        if (size < 0) {
                            dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            dec.queueInputBuffer(i, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val o = dec.dequeueOutputBuffer(info, TIMEOUT_US)
                if (o < 0) continue
                alive = System.nanoTime()
                try {
                    if (rate == 0) {
                        val f = dec.outputFormat
                        if (f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            f.getInteger(MediaFormat.KEY_PCM_ENCODING) != AudioFormat.ENCODING_PCM_16BIT
                        ) {
                            return null
                        }
                        rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        if (rate <= 0 || channels <= 0) return null
                        step = (rate / 22_050).coerceAtLeast(1)
                    }
                    if (info.size > 0) {
                        if (firstUs < 0) firstUs = info.presentationTimeUs
                        val buf = checkNotNull(dec.getOutputBuffer(o))
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        val pcm = buf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        while (pcm.remaining() >= channels) {
                            var s = 0f
                            repeat(channels) { s += pcm.get() }
                            acc += s / channels
                            if (++held == step) {
                                if (n == samples.size) samples = samples.copyOf(n * 2)
                                samples[n++] = acc / step / 32768f
                                acc = 0f
                                held = 0
                            }
                        }
                    }
                } finally {
                    dec.releaseOutputBuffer(o, false)
                }
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                if (firstUs >= 0 && info.presentationTimeUs - firstUs > LISTEN_US) break
            }
            if (n == 0) return null
            return Pcm(samples.copyOf(n), rate / step, firstUs)
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            codec?.release()
            extractor.release()
        }
    }
}
