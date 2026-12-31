package com.tetherlut.app.film

import android.content.Context
import android.media.MediaCodec
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.transformer.Codec
import androidx.media3.transformer.DefaultDecoderFactory
import com.tetherlut.edit.film.FilmSound
import com.tetherlut.edit.film.PcmKind
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Giải mã như mặc định, riêng âm thanh không nén thì tự đổi sang PCM 16 bit: clip XAVC S của máy Sony ghi PCM big-endian,
 * bộ giải mã "raw" của điện thoại trả nguyên byte ngược nên nghe thành tiếng rè.
 */
@OptIn(UnstableApi::class)
class FilmDecoders(context: Context) : Codec.DecoderFactory {
    private val base = DefaultDecoderFactory.Builder(context).setEnableDecoderFallback(true).build()

    override fun createForAudioDecoding(format: Format): Codec {
        val kind = if (format.sampleMimeType == MimeTypes.AUDIO_RAW) kindOf(format.pcmEncoding) else null
        return if (kind == null) base.createForAudioDecoding(format) else RawPcmDecoder(format, kind)
    }

    override fun createForVideoDecoding(format: Format, outputSurface: Surface, requestSdrToneMapping: Boolean): Codec =
        base.createForVideoDecoding(format, outputSurface, requestSdrToneMapping)

    companion object {
        internal fun kindOf(encoding: Int): PcmKind? = when (encoding) {
            C.ENCODING_PCM_8BIT -> PcmKind.U8
            C.ENCODING_PCM_16BIT -> PcmKind.S16LE
            C.ENCODING_PCM_16BIT_BIG_ENDIAN -> PcmKind.S16BE
            C.ENCODING_PCM_24BIT -> PcmKind.S24LE
            C.ENCODING_PCM_24BIT_BIG_ENDIAN -> PcmKind.S24BE
            C.ENCODING_PCM_32BIT -> PcmKind.S32LE
            C.ENCODING_PCM_32BIT_BIG_ENDIAN -> PcmKind.S32BE
            C.ENCODING_PCM_FLOAT -> PcmKind.F32LE
            else -> null
        }
    }
}

/** "Bộ giải mã" không qua MediaCodec: nhận một gói PCM, trả đúng gói đó ở dạng 16 bit little-endian. */
@OptIn(UnstableApi::class)
internal class RawPcmDecoder(private val input: Format, private val kind: PcmKind) : Codec {
    private val output: Format = input.buildUpon().setPcmEncoding(C.ENCODING_PCM_16BIT).build()
    private val inBuffer: ByteBuffer = direct(maxOf(input.maxInputSize, MIN_INPUT))
    private var outBuffer: ByteBuffer = direct(0)
    private val info = MediaCodec.BufferInfo()
    private var hasOutput = false
    private var inputEnded = false

    override fun getConfigurationFormat(): Format = input
    override fun getName(): String = "tetherlut.raw-pcm"
    override fun getInputSurface(): Surface = throw UnsupportedOperationException()
    override fun getInputFormat(): Format = input
    override fun getOutputFormat(): Format = output

    override fun maybeDequeueInputBuffer(inputBuffer: DecoderInputBuffer): Boolean {
        if (hasOutput || inputEnded) return false
        inBuffer.clear()
        inputBuffer.data = inBuffer
        return true
    }

    override fun queueInputBuffer(inputBuffer: DecoderInputBuffer) {
        check(!inputEnded && !hasOutput)
        val data = inputBuffer.data
        if (data != null && data.hasRemaining()) {
            val need = data.remaining() / kind.bytes * 2
            if (outBuffer.capacity() < need) outBuffer = direct(need)
            outBuffer.clear()
            kind.to16(data, outBuffer)
            outBuffer.flip()
            info.set(0, outBuffer.remaining(), inputBuffer.timeUs, MediaCodec.BUFFER_FLAG_KEY_FRAME)
            hasOutput = outBuffer.hasRemaining()
        }
        if (inputBuffer.isEndOfStream) inputEnded = true
        inputBuffer.data = null
    }

    override fun signalEndOfInputStream() = throw UnsupportedOperationException()
    override fun getOutputBuffer(): ByteBuffer? = if (hasOutput) outBuffer else null
    override fun getOutputBufferInfo(): MediaCodec.BufferInfo? = if (hasOutput) info else null

    override fun releaseOutputBuffer(render: Boolean) {
        hasOutput = false
    }

    override fun releaseOutputBuffer(renderPresentationTimeUs: Long) = releaseOutputBuffer(false)
    override fun isEnded(): Boolean = inputEnded && !hasOutput
    override fun release() = Unit

    private fun direct(size: Int) = ByteBuffer.allocateDirect(size).order(ByteOrder.LITTLE_ENDIAN)

    private companion object {
        const val MIN_INPUT = 512 * 1024
    }
}

/** Chỉnh độ to theo thời gian: [gainAt] nhận mili giây tính từ đầu đoạn này. */
@OptIn(UnstableApi::class)
internal class GainProcessor(private val gainAt: (Double) -> Float) : BaseAudioProcessor() {
    private var frame = 0L

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val f = inputAudioFormat
        val frames = inputBuffer.remaining() / f.bytesPerFrame
        val out = replaceOutputBuffer(frames * f.bytesPerFrame)
        FilmSound.applyGain(inputBuffer, out, f.channelCount, frame) { gainAt(it * 1000.0 / f.sampleRate) }
        frame += frames
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }

    override fun onFlush() {
        frame = 0
    }

    override fun onReset() {
        frame = 0
    }
}
