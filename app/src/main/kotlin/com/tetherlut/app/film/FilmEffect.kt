package com.tetherlut.app.film

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.tetherlut.app.beauty.SkinModels
import com.tetherlut.edit.beauty.LiveSkin

/** Đưa [FilmPainter] vào dây chuyền hình của Media3. [paint] được hỏi lại ở mỗi khung hình nên đổi màu lúc đang phát được ngay. */
@OptIn(UnstableApi::class)
class FilmEffect(private val beauty: Beauty? = null, private val paint: () -> FilmPaint) : GlEffect {
    /** Phần nhận dạng cho bước làm đẹp. [live] = đang phát thử (xem [FilmSkin]). */
    class Beauty(val models: SkinModels, val live: Boolean, val log: (String) -> Unit, val onError: () -> Unit = {})

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        if (useHdr) throw VideoFrameProcessingException("Phim chỉ dựng ở màu SDR")
        return Program(beauty, paint)
    }

    private class Program(private val beauty: Beauty?, private val paint: () -> FilmPaint) : BaseGlShaderProgram(false, 1) {
        private var painter: FilmPainter? = null
        private var skin: FilmSkin? = null
        private var w = 0
        private var h = 0
        private var out = Size(0, 0)

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            w = inputWidth
            h = inputHeight
            out = paint().let { Size(it.outW, it.outH) }
            return out
        }

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            try {
                val p = painter ?: FilmPainter().also { painter = it }
                val now = paint().copy(outW = out.width, outH = out.height)
                if (skin == null && beauty != null && LiveSkin.wanted(now.params)) {
                    skin = FilmSkin(beauty.models, beauty.live, beauty.log, beauty.onError)
                }
                p.draw(inputTexId, w, h, now, skin)
            } catch (e: RuntimeException) {
                throw VideoFrameProcessingException(e, presentationTimeUs)
            }
        }

        override fun release() {
            super.release()
            runCatching { skin?.close() }
            skin = null
            runCatching { painter?.release() }
            painter = null
        }
    }
}
