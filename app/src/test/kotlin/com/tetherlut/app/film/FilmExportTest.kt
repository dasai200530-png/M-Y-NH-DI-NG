package com.tetherlut.app.film

import android.content.Context
import android.media.MediaCodec
import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.transformer.Muxer
import androidx.media3.transformer.Codec
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.test.core.app.ApplicationProvider
import com.tetherlut.edit.film.FilmClip
import com.tetherlut.edit.film.FilmFit
import com.tetherlut.edit.film.FilmLook
import com.tetherlut.edit.film.FilmMusic
import com.tetherlut.edit.film.FilmProject
import com.tetherlut.edit.film.PcmKind
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.video.WavWriter
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Chạy Transformer thật (đọc tệp, cắt, giải mã, trộn tiếng) với bộ mã hóa và bộ ghi giả chỉ hứng PCM. Tệp `twos.mov` có
 * tiếng PCM 16 bit big-endian giống clip XAVC S của máy Sony. Hình cần GPU nên không chạy được ở đây.
 */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class FilmExportTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun clip(id: String, inMs: Long = 0, outMs: Long = 2000) =
        FilmClip(id, Uri.fromFile(sine).toString(), id, 2000, 1920, 1080, hasAudio = true, inMs = inMs, outMs = outMs)

    private val sine: File by lazy {
        File(context.cacheDir, "twos.mov").also { f ->
            f.writeBytes(checkNotNull(javaClass.getResourceAsStream("/film/twos.mov")).readBytes())
        }
    }

    private fun paint(c: FilmClip) = FilmPaint(1080, 1920, FilmLook.params(EditLayer()), null, FilmFit.FILL, c.focusX, c.focusY)

    @Test
    fun `tieng big-endian cua may Sony ra dung, cat va noi dung do dai`() {
        val p = FilmProject(clips = listOf(clip("a", 500, 1500), clip("b", 0, 500)))
        val pcm = export(FilmComposer.compose(p, null, paint = ::paint))
        assertEquals(1500.0, pcm.ms, 60.0)
        // Sin 440 Hz biên độ 0,5. Đọc ngược byte sẽ thành tiếng rè: RMS lệch hẳn và đổi dấu loạn xạ.
        assertEquals(0.5 / sqrt(2.0), pcm.rms(100, 900), 0.02)
        assertEquals(440.0, pcm.hz(100, 900), 15.0)
        assertEquals(440.0, pcm.hz(1100, 1400), 25.0)
    }

    /** Tiếng phải dài đúng bằng hình của clip đó, nếu không thì mọi clip sau bị lệch tiếng. */
    @Test
    fun `clip tua nhanh, quay cham van co tieng dung do dai va cao do`() {
        for (speed in listOf(0.25f, 0.5f, 1.5f, 2f)) {
            val p = FilmProject(clips = listOf(clip("a").copy(speed = speed), clip("b", 0, 1000)))
            val pcm = export(FilmComposer.compose(p, null, paint = ::paint))
            val first = p.clips[0].playMs.toInt()
            assertEquals("tốc độ $speed", p.totalMs.toDouble(), pcm.ms, 60.0)
            assertEquals("cao độ ở $speed", 440.0, pcm.hz(200, first - 200), 15.0)
            assertEquals("độ to ở $speed", 0.5 / sqrt(2.0), pcm.rms(200, first - 200), 0.05)
            assertEquals(440.0, pcm.hz(first + 200, first + 900), 15.0)
        }
        val quiet = FilmProject(clips = listOf(clip("a").copy(speed = 2f)), clipVolume = 0.5f)
        assertEquals(0.25 / sqrt(2.0), export(FilmComposer.compose(quiet, null, paint = ::paint)).rms(200, 800), 0.03)
    }

    @Test
    fun `nhac phat lai cho du phim va nho dan o cuoi, tieng clip nhan do to`() {
        val song = File(context.cacheDir, "song.wav").apply { writeBytes(WavWriter.sine(48000, 2, 1, 1000)) }
        val quiet = FilmProject(clips = listOf(clip("a"), clip("b")), clipVolume = 0f)
        val pcm = export(FilmComposer.compose(quiet.copy(music = FilmMusic(track = "x")), FilmTrack(song, 1000, 0, 0.5f), paint = ::paint))
        assertEquals(4000.0, pcm.ms, 60.0)
        // Tiếng clip đã tắt nên chỉ còn nhạc 1000 Hz, có ở mọi lượt phát lại.
        assertEquals(1000.0, pcm.hz(200, 900), 30.0)
        assertEquals(1000.0, pcm.hz(2200, 2900), 30.0)
        assertTrue(pcm.rms(200, 900) > 0.02)
        assertEquals(pcm.rms(200, 900), pcm.rms(1200, 1900), 0.02)
        assertTrue("cuối phim phải nhỏ dần", pcm.rms(3850, 3950) < pcm.rms(200, 900) * 0.2)

        val half = export(FilmComposer.compose(quiet.copy(clipVolume = 0.5f), null, paint = ::paint))
        assertEquals(0.25 / sqrt(2.0), half.rms(200, 1800), 0.02)
    }

    @Test
    fun `bo giai ma PCM giu du lieu, moc gio va bao het dung luc`() {
        val f = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).setChannelCount(1).setSampleRate(48000)
            .setPcmEncoding(androidx.media3.common.C.ENCODING_PCM_16BIT_BIG_ENDIAN).build()
        val d = RawPcmDecoder(f, checkNotNull(FilmDecoders.kindOf(f.pcmEncoding)))
        assertEquals(androidx.media3.common.C.ENCODING_PCM_16BIT, d.outputFormat.pcmEncoding)
        assertNull(d.outputBuffer)
        val b = DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_DISABLED)
        assertTrue(d.maybeDequeueInputBuffer(b))
        assertTrue(d.maybeDequeueInputBuffer(b)) // hỏi lại trước khi nạp vẫn được
        b.data!!.put(byteArrayOf(0x12, 0x34, 0x7F, -1)).flip()
        b.timeUs = 1234
        d.queueInputBuffer(b)
        assertFalse(d.maybeDequeueInputBuffer(b))
        assertEquals(1234, d.outputBufferInfo!!.presentationTimeUs)
        val out = d.outputBuffer!!
        assertEquals(0x1234, out.short.toInt())
        assertEquals(0x7FFF, out.short.toInt())
        assertFalse(out.hasRemaining())
        d.releaseOutputBuffer(false)
        assertFalse(d.isEnded)
        b.clear()
        assertTrue(d.maybeDequeueInputBuffer(b))
        b.addFlag(androidx.media3.common.C.BUFFER_FLAG_END_OF_STREAM)
        b.data!!.flip()
        d.queueInputBuffer(b)
        assertTrue(d.isEnded)
        assertEquals(PcmKind.S24BE, FilmDecoders.kindOf(androidx.media3.common.C.ENCODING_PCM_24BIT_BIG_ENDIAN))
        assertNull(FilmDecoders.kindOf(androidx.media3.common.C.ENCODING_INVALID))
    }

    private class Pcm(val data: ShortArray, val rate: Int, val channels: Int) {
        val ms: Double get() = data.size * 1000.0 / channels / rate
        private fun left(fromMs: Int, toMs: Int): List<Double> =
            (fromMs * rate / 1000 until toMs * rate / 1000).map { data[it * channels] / 32768.0 }

        fun rms(fromMs: Int, toMs: Int): Double = left(fromMs, toMs).let { v -> sqrt(v.sumOf { it * it } / v.size) }
        fun hz(fromMs: Int, toMs: Int): Double =
            left(fromMs, toMs).zipWithNext().count { (a, b) -> a < 0 && b >= 0 } * 1000.0 / abs(toMs - fromMs)
    }

    private fun export(c: Composition): Pcm {
        val encoder = CatchingEncoder()
        val result = AtomicReference<Any?>()
        val t = Transformer.Builder(context)
            .setAssetLoaderFactory(DefaultAssetLoaderFactory(context, FilmDecoders(context), Clock.DEFAULT))
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(object : Codec.EncoderFactory {
                override fun createForAudioEncoding(format: Format): Codec = encoder.also { it.open(format) }
                override fun createForVideoEncoding(format: Format): Codec = throw UnsupportedOperationException()
            })
            .setMuxerFactory(NullMuxer)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) = result.set(exportResult)
                override fun onError(composition: Composition, exportResult: ExportResult, e: ExportException) = result.set(e)
            })
            .build()
        t.start(c, File(context.cacheDir, "out.mp4").path)
        val giveUp = System.nanoTime() + 20_000_000_000
        while (result.get() == null) {
            check(System.nanoTime() < giveUp) { "Transformer không xong" }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(5))
            Thread.sleep(1)
        }
        (result.get() as? Exception)?.let { throw it }
        val bytes = ByteBuffer.wrap(encoder.bytes.toByteArray()).order(ByteOrder.nativeOrder()).asShortBuffer()
        return Pcm(ShortArray(bytes.remaining()).also { bytes.get(it) }, encoder.input.sampleRate, encoder.input.channelCount)
    }

    /** "Bộ mã hóa AAC" chỉ chép lại PCM nhận được. */
    private class CatchingEncoder : Codec {
        lateinit var input: Format
        val bytes = ByteArrayOutputStream()
        private val buffer = ByteBuffer.allocateDirect(64 * 1024).order(ByteOrder.nativeOrder())
        private val info = MediaCodec.BufferInfo()
        private var full = false
        private var ended = false

        fun open(f: Format) {
            input = f
        }

        override fun getConfigurationFormat() = input
        override fun getName() = "bat-pcm"
        override fun getInputSurface(): Surface = throw UnsupportedOperationException()
        override fun getInputFormat() = input
        override fun getOutputFormat(): Format = input.buildUpon().setSampleMimeType(MimeTypes.AUDIO_AAC).build()
        override fun signalEndOfInputStream() = Unit
        override fun maybeDequeueInputBuffer(inputBuffer: DecoderInputBuffer): Boolean {
            if (full || ended) return false
            buffer.clear()
            inputBuffer.data = buffer
            return true
        }

        override fun queueInputBuffer(inputBuffer: DecoderInputBuffer) {
            val b = checkNotNull(inputBuffer.data)
            val part = ByteArray(b.remaining())
            b.duplicate().get(part)
            bytes.write(part)
            if (inputBuffer.isEndOfStream) ended = true
            info.set(0, part.size, inputBuffer.timeUs, MediaCodec.BUFFER_FLAG_KEY_FRAME)
            full = part.isNotEmpty()
        }

        override fun getOutputBuffer() = if (full) buffer else null
        override fun getOutputBufferInfo() = if (full) info else null
        override fun releaseOutputBuffer(render: Boolean) {
            full = false
        }

        override fun releaseOutputBuffer(renderPresentationTimeUs: Long) = releaseOutputBuffer(false)
        override fun isEnded() = ended && !full
        override fun release() = Unit
    }

    private object NullMuxer : Muxer.Factory {
        override fun create(path: String): Muxer {
            File(path).writeBytes(byteArrayOf(0))
            return object : Muxer {
                private var next = 0
                override fun addTrack(format: Format): Int = next++
                override fun writeSampleData(trackId: Int, byteBuffer: ByteBuffer, bufferInfo: MediaCodec.BufferInfo) = Unit
                override fun addMetadataEntry(metadataEntry: Metadata.Entry) = Unit
                override fun close() = Unit
            }
        }

        override fun getSupportedSampleMimeTypes(trackType: Int): com.google.common.collect.ImmutableList<String> =
            com.google.common.collect.ImmutableList.of(MimeTypes.AUDIO_AAC, MimeTypes.VIDEO_H264)
    }
}
