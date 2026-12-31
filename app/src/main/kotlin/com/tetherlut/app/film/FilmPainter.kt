package com.tetherlut.app.film

import android.graphics.Bitmap
import android.opengl.GLES30
import com.tetherlut.app.render.BeautyPasses
import com.tetherlut.app.render.BeautyShader
import com.tetherlut.app.render.BeautyUniforms
import com.tetherlut.app.render.ColorShader
import com.tetherlut.app.render.EffectShader
import com.tetherlut.app.render.GlLut
import com.tetherlut.app.render.GlSkinMasks
import com.tetherlut.app.render.createRenderTarget
import com.tetherlut.app.render.createSourceTexture
import com.tetherlut.app.render.halfFloatRenderable
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.beauty.CropRect
import com.tetherlut.edit.beauty.LiveSkin
import com.tetherlut.edit.effects.EffectSettings
import com.tetherlut.edit.film.FilmFit
import com.tetherlut.edit.film.FilmPlacement
import com.tetherlut.edit.lut.CubeLut
import com.tetherlut.edit.video.PxRect
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.ceil

/** Mọi thứ cần để vẽ một khung hình của phim. [logo] = lớp phủ trong suốt cùng tỉ lệ với khung. */
data class FilmPaint(
    val outW: Int,
    val outH: Int,
    val params: EditParams,
    val lut: CubeLut?,
    val fit: FilmFit,
    val focusX: Float,
    val focusY: Float,
    val logo: Bitmap? = null,
    /** Clip của khung này: đổi clip thì mặt nạ da của clip trước bị bỏ. */
    val clip: String = "",
)

/** Mã GLSL ES 3.00 riêng của phim; màu và hiệu ứng dùng lại shader của ảnh. */
object FilmShaderSource {
    /** Góc (0,0)..(1,1) của hình vẽ → [uPosRect] (NDC) và [uTexRect] (tọa độ 0..1 của hình nguồn). */
    val VERTEX: String = """
        #version 300 es
        layout(location = 0) in vec2 aCorner;
        uniform vec4 uPosRect;
        uniform vec4 uTexRect;
        out highp vec2 vTex;
        void main() {
            vTex = mix(uTexRect.xy, uTexRect.zw, aCorner);
            gl_Position = vec4(mix(uPosRect.xy, uPosRect.zw, aCorner), 0.0, 1.0);
        }
    """.trimIndent() + "\n"

    /** Thu phóng: trung bình của uTaps mẫu trải đều trong một điểm ảnh đích, nên thu nhỏ 4K không bị răng cưa. */
    val SCALE: String = """
        #version 300 es
        precision highp float;
        precision highp sampler2D;
        in highp vec2 vTex;
        out vec4 fragColor;
        uniform sampler2D uSrc;
        uniform ivec2 uTaps;
        uniform vec2 uStep;
        uniform float uGain;
        void main() {
            vec4 sum = vec4(0.0);
            for (int y = 0; y < uTaps.y; y++) {
                for (int x = 0; x < uTaps.x; x++) {
                    vec2 at = (vec2(ivec2(x, y)) + 0.5) / vec2(uTaps) - 0.5;
                    sum += texture(uSrc, vTex + at * uStep);
                }
            }
            sum /= float(uTaps.x * uTaps.y);
            fragColor = vec4(sum.rgb * uGain, sum.a);
        }
    """.trimIndent() + "\n"

    /** Làm mờ Gauss một chiều, bước uStep; chạy ngang rồi dọc trên bản thu nhỏ. */
    val BLUR: String = """
        #version 300 es
        precision highp float;
        precision highp sampler2D;
        in highp vec2 vTex;
        out vec4 fragColor;
        uniform sampler2D uSrc;
        uniform vec2 uStep;
        void main() {
            float w[5] = float[5](0.227027, 0.1945946, 0.1216216, 0.054054, 0.016216);
            vec3 c = texture(uSrc, vTex).rgb * w[0];
            for (int i = 1; i < 5; i++) {
                c += texture(uSrc, vTex + uStep * float(i)).rgb * w[i];
                c += texture(uSrc, vTex - uStep * float(i)).rgb * w[i];
            }
            fragColor = vec4(c, 1.0);
        }
    """.trimIndent() + "\n"
}

/**
 * Vẽ một khung hình của phim vào framebuffer đang gắn: đặt clip vào khung (cắt đầy hoặc nền mờ) → làm đẹp da → màu và LUT → hiệu ứng →
 * logo. Hình nguồn và framebuffer đích theo chiều OpenGL (hàng 0 ở dưới); các bước giữa giữ hàng 0 ở trên như ảnh, để tối
 * góc và lóa sáng nằm đúng chỗ như trên ảnh chụp. Tạo, dùng và [release] trên cùng luồng GL.
 */
class FilmPainter {
    private val color = ColorShader()
    private var effects: EffectShader? = null
    private val scale = Quad(FilmShaderSource.SCALE)
    private var blur: Quad? = null
    private var placed: Target? = null
    private var colored: Target? = null
    private var smallA: Target? = null
    private var smallB: Target? = null
    private var lutOf: CubeLut? = null
    private var lut: GlLut? = null
    private var logoOf: Bitmap? = null
    private var logo = 0
    private var beauty: BeautyPasses? = null
    private var small: Target? = null
    private var smallBitmap: Bitmap? = null
    private var smallBytes: ByteBuffer? = null
    private var skinOf: LiveSkin? = null
    private var skin: GlSkinMasks? = null
    private var clip = ""

    /** [skins] cho mặt nạ da khi [p] có chỉnh làm đẹp; null = bỏ qua bước đó. */
    fun draw(srcTexture: Int, srcW: Int, srcH: Int, p: FilmPaint, skins: FilmSkin? = null) {
        val back = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_FRAMEBUFFER_BINDING, back, 0)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_DITHER)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        if (p.lut !== lutOf) {
            lut?.delete()
            lut = null
            lut = p.lut?.let { GlLut.upload(it) }
            lutOf = p.lut
        }

        val place = FilmPlacement.place(srcW, srcH, p.outW, p.outH, p.fit, p.focusX, p.focusY)
        val a = target(placed, p.outW, p.outH, linear = false).also { placed = it }
        place.backdrop?.let { r ->
            // Bản mờ tính trên khung rất nhỏ: rẻ và mờ đều.
            val w = (p.outW / BACKDROP_DIV).coerceAtLeast(8)
            val h = (p.outH / BACKDROP_DIV).coerceAtLeast(8)
            val s = target(smallA, w, h, linear = true).also { smallA = it }
            val t = target(smallB, w, h, linear = true).also { smallB = it }
            s.bind()
            scale(srcTexture, FULL, floatArrayOf(r.x0, 1 - r.y0, r.x1, 1 - r.y1), srcW, srcH, w, h)
            val b = blur ?: Quad(FilmShaderSource.BLUR).also { blur = it }
            repeat(2) {
                t.bind()
                b.draw(s.texture, FULL, UNIT) { GLES30.glUniform2f(b.loc("uStep"), 1f / w, 0f) }
                s.bind()
                b.draw(t.texture, FULL, UNIT) { GLES30.glUniform2f(b.loc("uStep"), 0f, 1f / h) }
            }
            a.bind()
            scale(s.texture, FULL, UNIT, w, h, p.outW, p.outH, gain = BACKDROP_GAIN)
        }
        a.bind()
        val r = place.src
        val tex = floatArrayOf(r.x0, 1 - r.y0, r.x1, 1 - r.y1)
        scale(srcTexture, ndc(place.dst, p.outW, p.outH), tex, srcW, srcH, place.dst.w, place.dst.h)

        val clean = if (skins == null) a.texture else beautify(a, place.dst, p, skins)
        val eff = EffectSettings.from(p.params)
        val texels = floatArrayOf(0f, 0f, p.outW.toFloat(), p.outH.toFloat())
        fun bindOutput() {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, back[0])
            GLES30.glViewport(0, 0, p.outW, p.outH)
        }
        if (eff.isIdentity) {
            bindOutput()
            color.draw(clean, lut, p.params, FLIPPED, texels)
        } else {
            val c = target(colored, p.outW, p.outH, linear = false).also { colored = it }
            c.bind()
            color.draw(clean, lut, p.params, FULL, texels)
            bindOutput()
            val e = effects ?: EffectShader().also { effects = it }
            e.draw(c.texture, null, eff, 0, 0, p.outW, p.outH, FLIPPED, texels)
        }
        drawLogo(p)
        val err = GLES30.glGetError()
        check(err == GLES30.GL_NO_ERROR) { "Lỗi GL 0x${Integer.toHexString(err)} khi vẽ khung phim" }
    }

    /** Khung [a] sau bước làm đẹp da (texture cùng cỡ, hàng 0 ở trên); chưa có mặt nạ thì trả chính nó. */
    private fun beautify(a: Target, dst: PxRect, p: FilmPaint, skins: FilmSkin): Int {
        if (!LiveSkin.wanted(p.params)) return a.texture
        if (p.clip != clip) {
            clip = p.clip
            skins.drop()
        }
        val now = if (skins.wants()) skins.update(readSmall(a), smallArea(dst, p)) else skins.current()
        if (now == null) return a.texture
        val plan = now.plan(p.params)
        if (plan.isIdentity) return a.texture
        val masks = skin
        if (now !== skinOf || masks == null) {
            if (masks != null && masks.fits(now.masks)) {
                masks.update(now.masks)
            } else {
                masks?.delete()
                skin = null
                skin = GlSkinMasks.upload(now.masks)
            }
            skinOf = now
        }
        val passes = beauty ?: BeautyPasses(BeautyShader(), halfFloatRenderable()) {}.also { beauty = it }
        return passes.run(BeautyUniforms(plan, p.outW, p.outH), skin, null, a.texture, 0, 0, 0, 0, p.outW, p.outH)
    }

    private fun smallArea(dst: PxRect, p: FilmPaint): CropRect {
        val (w, h) = FilmSkin.size(p.outW, p.outH)
        return FilmSkin.scaled(CropRect(dst.x, dst.y, dst.w, dst.h), p.outW, p.outH, w, h)
    }

    /** Bản thu nhỏ của [a] về CPU để dò mặt và da, hàng trên trước như bitmap. */
    private fun readSmall(a: Target): Bitmap {
        val (w, h) = FilmSkin.size(a.w, a.h)
        val t = target(small, w, h, linear = false).also { small = it }
        t.bind()
        scale(a.texture, FULL, UNIT, a.w, a.h, w, h)
        val bytes = smallBytes?.takeIf { it.capacity() == w * h * 4 }
            ?: ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder()).also { smallBytes = it }
        val bitmap = smallBitmap?.takeIf { it.width == w && it.height == h }
            ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { smallBitmap = it }
        bytes.position(0)
        GLES30.glPixelStorei(GLES30.GL_PACK_ALIGNMENT, 1)
        GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, bytes)
        bytes.position(0)
        bitmap.copyPixelsFromBuffer(bytes)
        return bitmap
    }

    private fun drawLogo(p: FilmPaint) {
        if (p.logo !== logoOf) {
            if (logo != 0) GLES30.glDeleteTextures(1, intArrayOf(logo), 0)
            logo = p.logo?.let { createSourceTexture(it) } ?: 0
            if (logo != 0) setLinear(logo)
            logoOf = p.logo
        }
        val b = p.logo ?: return
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA) // bitmap Android đã nhân sẵn alpha
        scale(logo, FLIPPED, UNIT, b.width, b.height, p.outW, p.outH)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun scale(tex: Int, pos: FloatArray, rect: FloatArray, srcW: Int, srcH: Int, dstW: Int, dstH: Int, gain: Float = 1f) {
        val stepX = (rect[2] - rect[0]) / dstW
        val stepY = (rect[3] - rect[1]) / dstH
        scale.draw(tex, pos, rect) {
            GLES30.glUniform2i(scale.loc("uTaps"), taps(abs(stepX) * srcW), taps(abs(stepY) * srcH))
            GLES30.glUniform2f(scale.loc("uStep"), stepX, stepY)
            GLES30.glUniform1f(scale.loc("uGain"), gain)
        }
    }

    private fun target(old: Target?, w: Int, h: Int, linear: Boolean): Target {
        if (old != null && old.w == w && old.h == h) return old
        old?.delete()
        return Target(w, h).also { if (linear) setLinear(it.texture) }
    }

    private fun setLinear(tex: Int) {
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    fun release() {
        color.release()
        effects?.release()
        scale.release()
        blur?.release()
        beauty?.release()
        skin?.delete()
        listOf(placed, colored, smallA, smallB, small).forEach { it?.delete() }
        lut?.delete()
        if (logo != 0) GLES30.glDeleteTextures(1, intArrayOf(logo), 0)
    }

    private class Target(val w: Int, val h: Int) {
        private val tex = IntArray(1)
        private val fbo = IntArray(1)
        val texture: Int get() = tex[0]

        init {
            createRenderTarget(w, h, tex, fbo)
        }

        fun bind() {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo[0])
            GLES30.glViewport(0, 0, w, h)
        }

        fun delete() {
            GLES30.glDeleteFramebuffers(1, fbo, 0)
            GLES30.glDeleteTextures(1, tex, 0)
        }
    }

    private class Quad(fragment: String) {
        private val program = ColorShader.linkProgram(FilmShaderSource.VERTEX, fragment)
        private val locations = HashMap<String, Int>()
        private val corners: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
            position(0)
        }

        fun loc(name: String): Int = locations.getOrPut(name) { GLES30.glGetUniformLocation(program, name) }

        inline fun draw(tex: Int, pos: FloatArray, rect: FloatArray, uniforms: () -> Unit) {
            GLES30.glUseProgram(program)
            GLES30.glUniform4fv(loc("uPosRect"), 1, pos, 0)
            GLES30.glUniform4fv(loc("uTexRect"), 1, rect, 0)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
            GLES30.glUniform1i(loc("uSrc"), 0)
            uniforms()
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, corners)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            GLES30.glDisableVertexAttribArray(0)
        }

        fun release() = GLES30.glDeleteProgram(program)
    }

    companion object {
        private const val BACKDROP_DIV = 12
        private const val BACKDROP_GAIN = 0.62f
        private const val MAX_TAPS = 6
        private val FULL = floatArrayOf(-1f, -1f, 1f, 1f)
        private val FLIPPED = floatArrayOf(-1f, 1f, 1f, -1f)
        private val UNIT = floatArrayOf(0f, 0f, 1f, 1f)

        /** Số mẫu mỗi chiều khi một điểm ảnh đích phủ [ratio] điểm ảnh nguồn (mỗi mẫu tuyến tính đã gộp gần 2 điểm). */
        internal fun taps(ratio: Float): Int = if (ratio <= 1.2f) 1 else ceil(ratio).toInt().coerceIn(2, MAX_TAPS)

        /** Khung [r] (điểm ảnh, gốc trên trái) → NDC khi hàng 0 của framebuffer là hàng trên cùng. */
        internal fun ndc(r: PxRect, w: Int, h: Int): FloatArray = floatArrayOf(
            2f * r.x / w - 1, 2f * r.y / h - 1, 2f * (r.x + r.w) / w - 1, 2f * (r.y + r.h) / h - 1,
        )
    }
}
