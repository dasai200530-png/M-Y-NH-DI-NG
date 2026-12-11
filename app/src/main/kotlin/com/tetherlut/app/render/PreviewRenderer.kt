package com.tetherlut.app.render

import android.graphics.Bitmap
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.beauty.BeautyPlan
import com.tetherlut.edit.beauty.SkinMasks
import com.tetherlut.edit.lut.CubeLut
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
 * With a beauty plan that is not identity, [BeautyShader] first renders the image (in pixels of the preview bitmap,
 * ruling R1) into a texture of the same size, which the color pass then draws to the screen. That texture is kept
 * until the image or the plan instance changes, so color-only changes skip the beauty pass. Errors are thrown on
 * the GL thread (the editor's SafeRenderer catches them).
 */
class PreviewRenderer(private val requestRender: () -> Unit) : GLSurfaceView.Renderer {
    private val lock = Any()

    // State shared with the UI thread (guarded by lock).
    private var image: Bitmap? = null
    private var imageDirty = false
    private var input = RenderInput(EditParams.DEFAULT, null, null)
    private var original = false

    // GL thread only.
    private var shader: ColorShader? = null
    private var srcTexture = 0
    private var imageW = 0
    private var imageH = 0
    private var glLut: GlLut? = null
    private var glLutSource: CubeLut? = null
    private var viewW = 0
    private var viewH = 0
    private var beautyShader: BeautyShader? = null
    private var masks: GlSkinMasks? = null
    private var masksSource: SkinMasks? = null
    private val beautyTexture = IntArray(1)
    private val beautyFbo = IntArray(1)
    private var beautyTexW = 0
    private var beautyTexH = 0
    private var beautyDrawn: BeautyPlan? = null // plan whose result is in beautyTexture (for the current image)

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
        beautyShader = null
        masks = null
        masksSource = null
        beautyTexture[0] = 0
        beautyFbo[0] = 0
        beautyTexW = 0
        beautyTexH = 0
        beautyDrawn = null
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
        synchronized(lock) {
            bitmap = image
            upload = imageDirty
            imageDirty = false
            p = if (original) EditParams.DEFAULT else input.params
            wantedLut = if (original) null else input.lut
            beauty = if (original) null else input.activeBeauty
        }

        if (upload && bitmap != null) {
            if (srcTexture != 0) GLES30.glDeleteTextures(1, intArrayOf(srcTexture), 0)
            srcTexture = createSourceTexture(bitmap)
            imageW = bitmap.width
            imageH = bitmap.height
            beautyDrawn = null
        }
        if (wantedLut !== glLutSource) {
            glLut?.delete()
            glLut = wantedLut?.let { GlLut.upload(it) }
            glLutSource = wantedLut
        }

        GLES30.glDisable(GLES30.GL_DITHER)
        GLES30.glDisable(GLES30.GL_BLEND)
        val s = shader
        val colorSrc = if (s != null && srcTexture != 0 && beauty != null) beautyPass(beauty) else srcTexture

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, viewW, viewH)
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        if (s == null) return
        if (srcTexture == 0 || viewW == 0 || viewH == 0) return

        // Fit inside the view; quad corner (0,0) = image top-left = NDC top-left.
        val imageAspect = imageW.toFloat() / imageH
        val viewAspect = viewW.toFloat() / viewH
        val sx = if (imageAspect > viewAspect) 1f else imageAspect / viewAspect
        val sy = if (imageAspect > viewAspect) viewAspect / imageAspect else 1f
        s.draw(
            colorSrc, glLut, p,
            posRect = floatArrayOf(-sx, sy, sx, -sy),
            texRect = floatArrayOf(0f, 0f, imageW.toFloat(), imageH.toFloat()),
        )
    }

    /** Renders [plan] over the whole source image into [beautyTexture] (unless already there); returns it. */
    private fun beautyPass(plan: BeautyPlan): Int {
        if (plan === beautyDrawn && beautyTexture[0] != 0) return beautyTexture[0]
        val bs = beautyShader ?: BeautyShader().also { beautyShader = it }
        val u = BeautyUniforms(plan, imageW, imageH)
        if (u.hasSkin && (masks == null || masksSource !== plan.masks)) {
            masks?.delete()
            masks = null
            masks = GlSkinMasks.upload(plan.masks!!)
            masksSource = plan.masks
        }
        if (beautyTexture[0] == 0 || beautyTexW != imageW || beautyTexH != imageH) {
            deleteBeautyTarget()
            beautyTexW = imageW
            beautyTexH = imageH
            createRenderTarget(imageW, imageH, beautyTexture, beautyFbo)
        }
        while (GLES30.glGetError() != GLES30.GL_NO_ERROR) Unit // drop stale errors so the check below is ours
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, beautyFbo[0])
        GLES30.glViewport(0, 0, imageW, imageH)
        // Quad corner (0,0) = framebuffer row 0 = texel row 0 = image top row, as in a source texture.
        bs.draw(
            srcTexture, 0, 0, u, masks,
            posRect = floatArrayOf(-1f, -1f, 1f, 1f),
            texRect = floatArrayOf(0f, 0f, imageW.toFloat(), imageH.toFloat()),
        )
        val err = GLES30.glGetError()
        check(err == GLES30.GL_NO_ERROR) {
            "Lỗi GL 0x${Integer.toHexString(err)} ở lượt làm đẹp xem trước (${imageW}x$imageH)"
        }
        beautyDrawn = plan
        return beautyTexture[0]
    }

    private fun deleteBeautyTarget() {
        if (beautyFbo[0] != 0) GLES30.glDeleteFramebuffers(1, beautyFbo, 0)
        if (beautyTexture[0] != 0) GLES30.glDeleteTextures(1, beautyTexture, 0)
        beautyFbo[0] = 0
        beautyTexture[0] = 0
    }
}
