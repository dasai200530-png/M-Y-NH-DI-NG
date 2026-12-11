package com.tetherlut.app.render

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.lut.CubeLut
import com.tetherlut.edit.render.Tile
import com.tetherlut.edit.render.TilePlanner
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext

/**
 * Full-resolution renderer for export: an EGL14 pbuffer context + FBO on its own HandlerThread. Every GL call
 * runs on that thread. The image is processed in tiles from [TilePlanner] (margin 1, so the 3x3 neighborhood is
 * seamless across tiles) with the same shader as the preview. With a beauty plan the margin grows by
 * `BeautyPlan.marginPx` (warp + smoothing reach) and each tile first runs [BeautyShader] over the tile plus 1 px
 * into an intermediate texture, which the color pass then reads; all beauty coordinates are full-image pixels.
 *
 * The constructor initializes EGL synchronously (short). If that fails the error is logged, [maxTextureSize] is 0
 * and [render] throws with the reason.
 */
class OffscreenRenderer(private val log: (String) -> Unit) {
    private val thread = HandlerThread("gl-offscreen").apply { start() }
    private val handler = Handler(thread.looper)
    private val dispatcher = handler.asCoroutineDispatcher("gl-offscreen")

    // GL thread only.
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var shader: ColorShader? = null
    private var beautyShader: BeautyShader? = null // compiled on first beauty render

    @Volatile
    private var closed = false
    private val initError: String?

    val maxTextureSize: Int

    init {
        var max = 0
        initError = try {
            max = runBlocking(dispatcher) { initGl() }
            log("GPU offscreen: GL_MAX_TEXTURE_SIZE = $max")
            null
        } catch (e: Exception) {
            val msg = "Không khởi tạo được GPU offscreen: ${e.message ?: e.javaClass.simpleName}"
            log(msg)
            runCatching { runBlocking(dispatcher) { releaseGl() } }
            msg
        }
        maxTextureSize = max
    }

    /** Renders [src] with [p] and [lut], no beauty pass; the result has the same size as [src] (ARGB_8888, opaque). */
    suspend fun render(src: Bitmap, p: EditParams, lut: CubeLut?): Bitmap = render(src, RenderInput(p, lut, null))

    /**
     * Renders [src] with [input]; the result has the same size as [src] (ARGB_8888, opaque). A beauty plan that is
     * not identity adds a first pass (BeautyShader into an intermediate texture) before the color pass.
     */
    suspend fun render(src: Bitmap, input: RenderInput): Bitmap =
        renderTiled(src, input, tileSize(tileMargin(src.width, src.height, input)))

    /** Same as [render] with an explicit tile size (GpuSelfCheck uses a small one to test the seams). */
    internal suspend fun renderTiled(src: Bitmap, input: RenderInput, maxTile: Int): Bitmap {
        initError?.let { throw IllegalStateException(it) }
        check(!closed) { "OffscreenRenderer đã đóng" }
        val margin = tileMargin(src.width, src.height, input)
        check(maxTile - 2 * margin > 0) {
            "Lề khối $margin px quá lớn cho khối $maxTile px (GL_MAX_TEXTURE_SIZE $maxTextureSize)"
        }
        val argb = if (src.config == Bitmap.Config.ARGB_8888) src else src.copy(Bitmap.Config.ARGB_8888, false)
        try {
            return withContext(dispatcher) {
                check(!closed) { "OffscreenRenderer đã đóng" }
                renderOnGlThread(argb, input, TilePlanner.plan(argb.width, argb.height, maxTile, margin))
            }
        } finally {
            if (argb !== src) argb.recycle()
        }
    }

    /**
     * Source margin per tile side: 1 for the color pass's 3x3 kernel, plus the beauty plan's warp + smoothing reach
     * when there is a beauty pass (its output must cover the tile plus that 1 px).
     */
    private fun tileMargin(w: Int, h: Int, input: RenderInput): Int = 1 + (input.activeBeauty?.marginPx(w, h) ?: 0)

    /** 2048 px tiles, grown up to GL_MAX_TEXTURE_SIZE when a large beauty margin would leave tiles too small. */
    private fun tileSize(margin: Int): Int {
        val base = minOf(2048, maxTextureSize)
        return if (base - 2 * margin >= 256) base else minOf(maxTextureSize, 2 * margin + 1024)
    }

    fun close() {
        if (closed) return
        closed = true
        handler.post {
            releaseGl()
            thread.quitSafely()
        }
    }

    private suspend fun renderOnGlThread(src: Bitmap, input: RenderInput, tiles: List<Tile>): Bitmap {
        val s = shader ?: error("shader chưa sẵn sàng")
        val beauty = input.activeBeauty
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val tileW = tiles.maxOf { it.w }
        val tileH = tiles.maxOf { it.h }
        var glLut: GlLut? = null
        var masks: GlSkinMasks? = null
        val fbo = IntArray(1)
        val target = IntArray(1)
        val beautyFbo = IntArray(1)
        val beautyTarget = IntArray(1)
        var srcTexture = 0
        try {
            glLut = input.lut?.let { GlLut.upload(it) }

            // Beauty pass: full-image uniforms, masks uploaded once, an intermediate target of tile + 1 px per side.
            var bs: BeautyShader? = null
            var u: BeautyUniforms? = null
            if (beauty != null) {
                bs = beautyShader ?: BeautyShader().also { beautyShader = it }
                u = BeautyUniforms(beauty, src.width, src.height)
                if (u.hasSkin) masks = GlSkinMasks.upload(beauty.masks!!)
                createRenderTarget(tileW + 2, tileH + 2, beautyTarget, beautyFbo)
            }
            createRenderTarget(tileW, tileH, target, fbo)
            GLES30.glDisable(GLES30.GL_DITHER)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glPixelStorei(GLES30.GL_PACK_ALIGNMENT, 1)

            val readBuf = ByteBuffer.allocateDirect(tileW * tileH * 4).order(ByteOrder.nativeOrder())
            for (t in tiles) {
                coroutineContext.ensureActive()
                val region = Bitmap.createBitmap(src, t.srcX, t.srcY, t.srcW, t.srcH)
                srcTexture = createSourceTexture(region)
                if (region !== src) region.recycle()

                // Quad corner (0,0) = NDC bottom-left = framebuffer row 0 = first row glReadPixels returns,
                // mapped to tile row 0 of the source: the read-back buffer is top-down like a Bitmap.
                val colorSrc: Int
                val ox: Float
                val oy: Float
                if (bs != null && u != null) {
                    // Pass 1: full-image pixels (t.x-1, t.y-1) .. (t.x+t.w+1, t.y+t.h+1); the shader clamps to the
                    // image, so outside rows/columns repeat the edge like the color pass's own clamp.
                    GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, beautyFbo[0])
                    GLES30.glViewport(0, 0, t.w + 2, t.h + 2)
                    bs.draw(
                        srcTexture, t.srcX, t.srcY, u, masks,
                        posRect = floatArrayOf(-1f, -1f, 1f, 1f),
                        texRect = floatArrayOf(
                            (t.x - 1).toFloat(), (t.y - 1).toFloat(), (t.x + t.w + 1).toFloat(), (t.y + t.h + 1).toFloat(),
                        ),
                    )
                    colorSrc = beautyTarget[0]
                    ox = 1f
                    oy = 1f
                } else {
                    colorSrc = srcTexture
                    ox = (t.x - t.srcX).toFloat()
                    oy = (t.y - t.srcY).toFloat()
                }
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo[0])
                GLES30.glViewport(0, 0, t.w, t.h)
                s.draw(
                    colorSrc, glLut, input.params,
                    posRect = floatArrayOf(-1f, -1f, 1f, 1f),
                    texRect = floatArrayOf(ox, oy, ox + t.w, oy + t.h),
                )
                readBuf.position(0)
                GLES30.glReadPixels(0, 0, t.w, t.h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, readBuf)
                val err = GLES30.glGetError()
                check(err == GLES30.GL_NO_ERROR) {
                    "Lỗi GL 0x${Integer.toHexString(err)} ở khối (${t.x},${t.y})" + if (bs != null) " (có lượt làm đẹp)" else ""
                }
                GLES30.glDeleteTextures(1, intArrayOf(srcTexture), 0)
                srcTexture = 0

                readBuf.position(0)
                val piece = Bitmap.createBitmap(t.w, t.h, Bitmap.Config.ARGB_8888)
                piece.copyPixelsFromBuffer(readBuf)
                val px = IntArray(t.w * t.h)
                piece.getPixels(px, 0, t.w, 0, 0, t.w, t.h)
                piece.recycle()
                out.setPixels(px, 0, t.w, t.x, t.y, t.w, t.h)
            }
            return out
        } catch (e: Throwable) {
            out.recycle()
            throw e
        } finally {
            if (srcTexture != 0) GLES30.glDeleteTextures(1, intArrayOf(srcTexture), 0)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            if (fbo[0] != 0) GLES30.glDeleteFramebuffers(1, fbo, 0)
            if (target[0] != 0) GLES30.glDeleteTextures(1, target, 0)
            if (beautyFbo[0] != 0) GLES30.glDeleteFramebuffers(1, beautyFbo, 0)
            if (beautyTarget[0] != 0) GLES30.glDeleteTextures(1, beautyTarget, 0)
            masks?.delete()
            glLut?.delete()
        }
    }

    private fun initGl(): Int {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(display != EGL14.EGL_NO_DISPLAY) { "eglGetDisplay thất bại" }
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "eglInitialize lỗi ${eglError()}" }

        val attribs = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        check(EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, count, 0) && count[0] > 0) {
            "không có cấu hình EGL cho OpenGL ES 3 (${eglError()})"
        }
        val config = configs[0]!!

        context = EGL14.eglCreateContext(
            display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0,
        )
        check(context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext (ES 3) lỗi ${eglError()}" }
        surface = EGL14.eglCreatePbufferSurface(
            display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0,
        )
        check(surface != EGL14.EGL_NO_SURFACE) { "eglCreatePbufferSurface lỗi ${eglError()}" }
        check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "eglMakeCurrent lỗi ${eglError()}" }

        val max = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, max, 0)
        check(max[0] >= 64) { "GL_MAX_TEXTURE_SIZE bất thường: ${max[0]}" }
        shader = ColorShader()
        return max[0]
    }

    private fun releaseGl() {
        shader?.release()
        shader = null
        beautyShader?.release()
        beautyShader = null
        if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
            // No eglTerminate: the default display is shared with the preview's GLSurfaceView.
            EGL14.eglReleaseThread()
        }
        surface = EGL14.EGL_NO_SURFACE
        context = EGL14.EGL_NO_CONTEXT
        display = EGL14.EGL_NO_DISPLAY
    }

    private fun eglError(): String = "0x${Integer.toHexString(EGL14.eglGetError())}"
}
