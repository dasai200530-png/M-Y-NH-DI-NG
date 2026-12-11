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
 * With a beauty plan that is not identity, [BeautyPasses] first renders the image (in pixels of the preview bitmap,
 * ruling R1) plus a 1 px edge into a texture, which the color pass then draws to the screen. That texture is kept
 * until the image or the plan instance changes, so color-only changes skip the beauty passes. If the beauty passes
 * fail (shader, framebuffer, ...), the GL error flags are cleared (at most 16 reads), the failure is logged once
 * through [log], [onBeautyFailed] is called (once per renderer, on the GL thread, so the editor can tell the user)
 * and, until the next GL context, the preview shows the color pass on the source image: color editing keeps
 * working. Other errors are thrown on the GL thread (the editor's SafeRenderer catches them).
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
        // Zoom about the view centre, then shift by the pan (NDC: x right, y up; pan is in view px, y down).
        val dx = 2f * px / viewW
        val dy = -2f * py / viewH
        s.draw(
            colorSrc, glLut, p,
            posRect = floatArrayOf(-sx * z + dx, sy * z + dy, sx * z + dx, -sy * z + dy),
            texRect = floatArrayOf(offset, offset, offset + imageW, offset + imageH),
        )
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
