package com.tetherlut.app.render

import android.graphics.Bitmap
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import com.tetherlut.edit.AdjustGroup
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.beauty.BeautyPlan
import com.tetherlut.edit.beauty.PersonMask
import com.tetherlut.edit.beauty.SkinMasks
import com.tetherlut.edit.effects.EffectMath
import com.tetherlut.edit.effects.EffectSettings
import com.tetherlut.edit.effects.LowImage
import com.tetherlut.edit.lut.CubeLut
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * On-screen preview for a GLSurfaceView (EGL context client version 3, RENDERMODE_WHEN_DIRTY).
 * Draws the image fitted to the view, aspect ratio kept, through the same shaders as the export.
 *
 * [setImage], [setInput], [setParams] and [showOriginal] may be called from any thread; they store the state and
 * call [requestRender] (the view's `requestRender`, controller ruling R3). The bitmap is kept (not copied) so it can
 * be re-uploaded after a context loss: do not recycle it while it is set. It should fit GL_MAX_TEXTURE_SIZE
 * (callers pass a screen-sized preview bitmap).
 *
 * With a beauty plan that is not identity, [BeautyPasses] first renders the image (in pixels of the preview bitmap,
 * ruling R1) plus a 1 px edge into a texture, which the color pass then draws to the screen. That texture is kept
 * until the image or the plan instance changes, so color-only changes skip the beauty passes. If the beauty passes
 * fail (shader, framebuffer, ...), the GL error flags are cleared (at most 16 reads), the failure is logged once
 * through [log], [onBeautyFailed] is called (once per renderer, on the GL thread, so the editor can tell the user)
 * and, until the next GL context, the preview shows the color pass on the source image: color editing keeps
 * working. Other errors are thrown on the GL thread (the editor's SafeRenderer catches them).
 *
 * Effects (plan 5): when the effect sliders are not all zero, the color pass renders into a texture of the preview
 * bitmap's size and [EffectShader] then draws that texture to the screen (same zoom/pan). The effect shader is
 * created on first use. The color texture and the low-resolution planes (read back from it, built on the GL thread
 * with the person mask for the background blur) are kept while only the effect sliders change; they are rebuilt when
 * the image, the color/beauty parameters, the LUT, the beauty plan or the person mask change. Normalized coordinates
 * and the long edge come from the preview size, so the look matches the export (see `EffectMath`). If the effects
 * pass fails (shader, framebuffer, ...), the failure is logged once and, until the next GL context, the preview shows
 * the image without effects. While the finger is held (original) no effect is drawn.
 */
class PreviewRenderer(
    private val requestRender: () -> Unit,
    private val log: (String) -> Unit = {},
    private val onBeautyFailed: () -> Unit = {},
) : GLSurfaceView.Renderer {
    private val lock = Any()

    // State shared with the UI thread (guarded by lock).
    private var image: Bitmap? = null
    private var imageDirty = false
    private var input = RenderInput(EditParams.DEFAULT, null, null)
    private var original = false
    private var zoom = 1f // viewport: zoom >= 1 and the image centre's offset from the view centre (view px)
    private var panX = 0f
    private var panY = 0f

    // GL thread only.
    private var shader: ColorShader? = null
    private var srcTexture = 0
    private var imageW = 0
    private var imageH = 0
    private var glLut: GlLut? = null
    private var glLutSource: CubeLut? = null
    private var viewW = 0
    private var viewH = 0
    private var beautyPasses: BeautyPasses? = null
    private var beautyFailed = false // for the current GL context
    private var beautyFailureReported = false // onBeautyFailed called (once per renderer)
    private var masks: GlSkinMasks? = null
    private var masksSource: SkinMasks? = null
    private var warpData: GlWarpData? = null // ops + restore textures of the plan in beautyTexture
    private var beautyTexture = 0 // last beauty output, valid while beautyDrawn is set
    private var beautyDrawn: BeautyPlan? = null // plan whose result is in beautyTexture (for the current image)

    // Effects stage (GL thread only).
    private var imageGen = 0 // bumped on every source upload
    private var effectShader: EffectShader? = null // created on first use
    private var effectsFailed = false // for the current GL context
    private var effectsFailureLogged = false // once per renderer
    private val colorTex = IntArray(1) // color pass output (image size), valid while colorValid
    private val colorFbo = IntArray(1)
    private var colorW = 0
    private var colorH = 0
    private var colorValid = false
    private var colorGen = 0 // bumped whenever the color texture is redrawn
    private var colorParams: EditParams? = null // params (effect items removed) of the color texture
    private var colorImageGen = -1
    private var colorLut: CubeLut? = null
    private var colorPlan: BeautyPlan? = null
    private var colorOffset = 0f
    private var lowImage: LowImage? = null
    private var lowImageGen = -1 // colorGen of lowImage
    private var glLow: GlEffectLow? = null
    private var lowGen = -1 // what glLow was built from
    private var lowPerson: PersonMask? = null
    private var lowPlan: BeautyPlan? = null
    private var lowFlags = -1
    private var readBuf: ByteBuffer? = null

    fun setImage(bitmap: Bitmap) {
        synchronized(lock) {
            image = bitmap
            imageDirty = true
        }
        requestRender()
    }

    fun setInput(input: RenderInput) {
        synchronized(lock) { this.input = input }
        requestRender()
    }

    fun setParams(p: EditParams, lut: CubeLut?) = setInput(RenderInput(p, lut, null))

    /**
     * Zoom (>= 1) and pan of the preview: [panX]/[panY] = offset of the image centre from the view centre in view px
     * (y down). The editor keeps the image covering the view (see `ViewTransform`).
     */
    fun setViewport(zoom: Float, panX: Float, panY: Float) {
        synchronized(lock) {
            this.zoom = zoom
            this.panX = panX
            this.panY = panY
        }
        requestRender()
    }

    fun showOriginal(on: Boolean) {
        synchronized(lock) { original = on }
        requestRender()
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // A new context: every old GL name is gone, rebuild from the kept state.
        shader = ColorShader()
        srcTexture = 0
        glLut = null
        glLutSource = null
        beautyPasses = null
        beautyFailed = false
        masks = null
        masksSource = null
        warpData = null // names died with the old context
        beautyTexture = 0
        beautyDrawn = null
        // Effects: the program, the color target and the low textures died with the old context.
        effectShader = null
        effectsFailed = false
        colorTex[0] = 0
        colorFbo[0] = 0
        colorW = 0
        colorH = 0
        colorValid = false
        glLow = null
        lowGen = -1
        synchronized(lock) { imageDirty = image != null }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewW = width
        viewH = height
    }

    override fun onDrawFrame(gl: GL10?) {
        val bitmap: Bitmap?
        val upload: Boolean
        val p: EditParams
        val wantedLut: CubeLut?
        val beauty: BeautyPlan?
        val person: PersonMask?
        val heldOriginal: Boolean
        val z: Float
        val px: Float
        val py: Float
        synchronized(lock) {
            z = zoom
            px = panX
            py = panY
            bitmap = image
            upload = imageDirty
            imageDirty = false
            p = if (original) EditParams.DEFAULT else input.params
            wantedLut = if (original) null else input.lut
            beauty = if (original) null else input.activeBeauty
            person = if (original) null else input.person
            heldOriginal = original
        }

        if (upload && bitmap != null) {
            if (srcTexture != 0) GLES30.glDeleteTextures(1, intArrayOf(srcTexture), 0)
            srcTexture = createSourceTexture(bitmap)
            imageW = bitmap.width
            imageH = bitmap.height
            beautyDrawn = null
            imageGen++
        }
        if (wantedLut !== glLutSource) {
            glLut?.delete()
            glLut = wantedLut?.let { GlLut.upload(it) }
            glLutSource = wantedLut
        }

        GLES30.glDisable(GLES30.GL_DITHER)
        GLES30.glDisable(GLES30.GL_BLEND)
        val s = shader
        // Color input: the beauty output (image + 1 px edge, so texel (1,1) = image pixel (0,0)) or the source.
        var colorSrc = srcTexture
        var offset = 0f
        if (s != null && srcTexture != 0 && beauty != null && !beautyFailed) {
            val t = beautyPass(beauty)
            if (t != 0) {
                colorSrc = t
                offset = 1f
            }
        }

        if (s != null && srcTexture != 0 && viewW != 0 && viewH != 0 && !effectsFailed) {
            var eff = EffectSettings.from(p)
            if (person == null && eff.bgBlur != 0f) eff = eff.copy(bgBlur = 0f) // no person mask: only that effect is skipped
            if (eff.isIdentity) {
                if (!heldOriginal) releaseEffectTargets() // nothing to keep for now (a held finger keeps them)
            } else if (drawWithEffects(s, eff, p, colorSrc, offset, wantedLut, beauty, person, z, px, py)) {
                return
            }
        }

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, viewW, viewH)
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        if (s == null) return
        if (srcTexture == 0 || viewW == 0 || viewH == 0) return

        // Fit inside the view, zoomed and panned (same math as the editor's touch transform); quad corner (0,0) =
        // image top-left = NDC top-left.
        val rect = ViewportMath.imageRect(viewW, viewH, imageW, imageH, z, px, py)
        s.draw(
            colorSrc, glLut, p,
            posRect = ViewportMath.ndcRect(rect, viewW, viewH),
            texRect = floatArrayOf(offset, offset, offset + imageW, offset + imageH),
        )
    }

    /**
     * Effects pass: color into [colorTex] (unless still valid), low planes (unless still valid), then the effects
     * shader to the screen. Returns false after logging if anything fails ([effectsFailed] stays set until the next
     * context), then the caller draws the image without effects.
     */
    private fun drawWithEffects(
        s: ColorShader,
        eff: EffectSettings,
        p: EditParams,
        colorSrc: Int,
        offset: Float,
        lut: CubeLut?,
        plan: BeautyPlan?,
        person: PersonMask?,
        z: Float,
        px: Float,
        py: Float,
    ): Boolean {
        try {
            val shader = effectShader ?: EffectShader().also { effectShader = it } // compiled on first use
            drainGlErrors() // drop stale errors so the check below is ours
            val colorOnly = p.copy(values = p.values.filterKeys { it.group != AdjustGroup.EFFECT }, locals = emptyList())
            if (!colorValid || colorW != imageW || colorH != imageH || colorImageGen != imageGen ||
                colorParams != colorOnly || colorLut !== lut || colorPlan !== plan || colorOffset != offset
            ) {
                if (colorW != imageW || colorH != imageH || colorTex[0] == 0) {
                    releaseColorTarget()
                    createRenderTarget(imageW, imageH, colorTex, colorFbo)
                    colorW = imageW
                    colorH = imageH
                }
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, colorFbo[0])
                GLES30.glViewport(0, 0, imageW, imageH)
                s.draw(
                    colorSrc, glLut, p,
                    posRect = floatArrayOf(-1f, -1f, 1f, 1f),
                    texRect = floatArrayOf(offset, offset, offset + imageW, offset + imageH),
                )
                colorValid = true
                colorGen++
                colorParams = colorOnly
                colorImageGen = imageGen
                colorLut = lut
                colorPlan = plan
                colorOffset = offset
            }

            var low: GlEffectLow? = null
            if (eff.needsLow) {
                val flags = (if (eff.bgBlur > 0f) 1 else 0) or (if (eff.bgBlur / 100f > 0.5f) 2 else 0) or
                    (if (eff.bloom > 0f) 4 else 0) or (if (eff.halation > 0f) 8 else 0) or
                    (if (eff.clarity != 0f) 16 else 0) or (if (eff.dehaze > 0f) 32 else 0)
                if (glLow == null || lowGen != colorGen || lowPerson !== person || lowPlan !== plan || lowFlags != flags) {
                    glLow?.delete()
                    glLow = null
                    val img = lowImage?.takeIf { lowImageGen == colorGen } ?: readLowImage().also {
                        lowImage = it
                        lowImageGen = colorGen
                    }
                    val personLow = if (eff.bgBlur > 0f && person != null) EffectMath.personLow(person, img.w, img.h, plan) else null
                    glLow = GlEffectLow.upload(EffectMath.buildLow(img, eff, personLow))
                    lowGen = colorGen
                    lowPerson = person
                    lowPlan = plan
                    lowFlags = flags
                }
                low = glLow
            }

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, viewW, viewH)
            GLES30.glClearColor(0f, 0f, 0f, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            val rect = ViewportMath.imageRect(viewW, viewH, imageW, imageH, z, px, py)
            // Normalized coordinates and the long edge are those of the preview image, as the export's are of its image.
            shader.draw(
                colorTex[0], low, eff, 0, 0, imageW, imageH,
                posRect = ViewportMath.ndcRect(rect, viewW, viewH),
                texRect = floatArrayOf(0f, 0f, imageW.toFloat(), imageH.toFloat()),
            )
            val err = GLES30.glGetError()
            check(err == GLES30.GL_NO_ERROR) { "Lỗi GL 0x${Integer.toHexString(err)} ở lượt hiệu ứng xem trước (${imageW}x$imageH)" }
            return true
        } catch (e: Exception) {
            effectsFailed = true
            colorValid = false
            val stale = drainGlErrors()
            releaseEffectTargets()
            if (!effectsFailureLogged) {
                effectsFailureLogged = true
                log(
                    "Xem trước: lượt hiệu ứng lỗi, hiện ảnh không hiệu ứng: ${e.javaClass.simpleName}: ${e.message}" +
                        if (stale > 0) " ($stale cờ lỗi GL đã xóa)" else "",
                )
            }
            return false
        }
    }

    /** The color target's pixels as a low image (rows read in order, never kept whole as ints). Needs [colorTex] drawn. */
    private fun readLowImage(): LowImage {
        val w = colorW
        val h = colorH
        val size = w * h * 4
        val buf = readBuf?.takeIf { it.capacity() >= size }
            ?: ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder()).also { readBuf = it }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, colorFbo[0])
        GLES30.glPixelStorei(GLES30.GL_PACK_ALIGNMENT, 1)
        buf.position(0)
        GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf)
        val err = GLES30.glGetError()
        check(err == GLES30.GL_NO_ERROR) { "Lỗi GL 0x${Integer.toHexString(err)} khi đọc ảnh màu cho hiệu ứng" }
        val bytes = ByteArray(w * 4)
        // Framebuffer row 0 = image top row (the quad's (0,0) corner), as in the offscreen renderer's read-back.
        return EffectMath.downscale(w, h) { y, out ->
            buf.position(y * w * 4)
            buf.get(bytes)
            for (x in 0 until w) {
                out[x] = (0xFF shl 24) or ((bytes[4 * x].toInt() and 0xFF) shl 16) or
                    ((bytes[4 * x + 1].toInt() and 0xFF) shl 8) or (bytes[4 * x + 2].toInt() and 0xFF)
            }
        }
    }

    private fun releaseColorTarget() {
        if (colorFbo[0] != 0) GLES30.glDeleteFramebuffers(1, colorFbo, 0)
        if (colorTex[0] != 0) GLES30.glDeleteTextures(1, colorTex, 0)
        colorFbo[0] = 0
        colorTex[0] = 0
        colorW = 0
        colorH = 0
        colorValid = false
    }

    /** Frees the color target, the low textures and the read-back buffer (the effect program stays compiled). */
    private fun releaseEffectTargets() {
        if (colorTex[0] == 0 && glLow == null && lowImage == null && readBuf == null) return
        releaseColorTarget()
        glLow?.delete()
        glLow = null
        lowGen = -1
        lowImage = null
        lowImageGen = -1
        lowPerson = null
        lowPlan = null
        colorParams = null
        colorLut = null
        colorPlan = null
        readBuf = null
    }

    /**
     * Renders [plan] over the whole image plus a 1 px edge (unless already done) and returns the output texture,
     * or 0 after logging if the beauty passes fail (then [beautyFailed] stays set until the next context).
     */
    private fun beautyPass(plan: BeautyPlan): Int {
        if (plan === beautyDrawn && beautyTexture != 0) return beautyTexture
        return try {
            val bp = beautyPasses ?: BeautyPasses(BeautyShader(), halfFloatRenderable(), log).also { beautyPasses = it }
            val u = BeautyUniforms(plan, imageW, imageH)
            if (u.hasMasks && (masks == null || masksSource !== plan.masks)) {
                masks?.delete()
                masks = null
                masks = GlSkinMasks.upload(plan.masks!!)
                masksSource = plan.masks
            }
            // Ops (and restore dots) of this plan as RGBA32F textures; the previous plan's are dropped first.
            warpData?.delete()
            warpData = null
            warpData = if (u.opCount > 0) GlWarpData.upload(u) else null
            drainGlErrors() // drop stale errors so the check below is ours
            // Quad corner (0,0) = framebuffer row 0 = texel row 0 = image top row, as in a source texture.
            // Masks kept from an earlier plan must not be used by a plan without masks (person factor 1).
            val t = bp.run(u, if (u.hasMasks) masks else null, warpData, srcTexture, 0, 0, -1, -1, imageW + 2, imageH + 2)
            val err = GLES30.glGetError()
            check(err == GLES30.GL_NO_ERROR) {
                "Lỗi GL 0x${Integer.toHexString(err)} ở lượt làm đẹp xem trước (${imageW}x$imageH)"
            }
            beautyTexture = t
            beautyDrawn = plan
            t
        } catch (e: Exception) {
            beautyFailed = true
            beautyDrawn = null
            // Clear the error flags the failure left, so the color pass and later checks start clean.
            val stale = drainGlErrors()
            log(
                "Xem trước: lượt làm đẹp lỗi, chỉ hiện chỉnh màu: ${e.javaClass.simpleName}: ${e.message}" +
                    if (stale > 0) " ($stale cờ lỗi GL đã xóa)" else "",
            )
            if (!beautyFailureReported) {
                beautyFailureReported = true
                onBeautyFailed()
            }
            0
        }
    }
}
