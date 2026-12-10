package com.tetherlut.app.render

import android.graphics.Bitmap
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.lut.CubeLut
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * On-screen preview for a GLSurfaceView (EGL context client version 3, RENDERMODE_WHEN_DIRTY).
 * Draws the image fitted to the view, aspect ratio kept, through the same shader as the export.
 *
 * [setImage], [setParams] and [showOriginal] may be called from any thread; they store the state and call
 * [requestRender] (the view's `requestRender`, controller ruling R3). The bitmap is kept (not copied) so it can
 * be re-uploaded after a context loss: do not recycle it while it is set. It should fit GL_MAX_TEXTURE_SIZE
 * (callers pass a screen-sized preview bitmap).
 */
class PreviewRenderer(private val requestRender: () -> Unit) : GLSurfaceView.Renderer {
    private val lock = Any()

    // State shared with the UI thread (guarded by lock).
    private var image: Bitmap? = null
    private var imageDirty = false
    private var params: EditParams = EditParams.DEFAULT
    private var lut: CubeLut? = null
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

    fun setImage(bitmap: Bitmap) {
        synchronized(lock) {
            image = bitmap
            imageDirty = true
        }
        requestRender()
    }

    fun setParams(p: EditParams, lut: CubeLut?) {
        synchronized(lock) {
            params = p
            this.lut = lut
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
        synchronized(lock) {
            bitmap = image
            upload = imageDirty
            imageDirty = false
            p = if (original) EditParams.DEFAULT else params
            wantedLut = if (original) null else lut
        }

        if (upload && bitmap != null) {
            if (srcTexture != 0) GLES30.glDeleteTextures(1, intArrayOf(srcTexture), 0)
            srcTexture = createSourceTexture(bitmap)
            imageW = bitmap.width
            imageH = bitmap.height
        }
        if (wantedLut !== glLutSource) {
            glLut?.delete()
            glLut = wantedLut?.let { GlLut.upload(it) }
            glLutSource = wantedLut
        }

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, viewW, viewH)
        GLES30.glDisable(GLES30.GL_DITHER)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        val s = shader ?: return
        if (srcTexture == 0 || viewW == 0 || viewH == 0) return

        // Fit inside the view; quad corner (0,0) = image top-left = NDC top-left.
        val imageAspect = imageW.toFloat() / imageH
        val viewAspect = viewW.toFloat() / viewH
        val sx = if (imageAspect > viewAspect) 1f else imageAspect / viewAspect
        val sy = if (imageAspect > viewAspect) viewAspect / imageAspect else 1f
        s.draw(
            srcTexture, glLut, p,
            posRect = floatArrayOf(-sx, sy, sx, -sy),
            texRect = floatArrayOf(0f, 0f, imageW.toFloat(), imageH.toFloat()),
        )
    }
}
