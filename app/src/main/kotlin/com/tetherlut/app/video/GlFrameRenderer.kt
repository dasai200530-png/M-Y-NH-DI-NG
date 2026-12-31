package com.tetherlut.app.video

import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLUtils
import com.tetherlut.edit.video.FrameDraw
import com.tetherlut.edit.video.NormRect
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

object GlQuad {
    /** Triangle strip 4 × (x, y, u, v); không lật dọc (hàng 0 của bitmap ở v = 0). */
    fun vertices(dest: NormRect, crop: NormRect): FloatArray {
        val l = 2f * dest.left - 1f
        val r = 2f * dest.right - 1f
        val t = 1f - 2f * dest.top
        val b = 1f - 2f * dest.bottom
        return floatArrayOf(
            l, t, crop.left, crop.top,
            l, b, crop.left, crop.bottom,
            r, t, crop.right, crop.top,
            r, b, crop.right, crop.bottom,
        )
    }
}

object VideoShaders {
    const val VERTEX = """
attribute vec2 aPos;
attribute vec2 aUv;
varying vec2 vUv;
void main() {
    gl_Position = vec4(aPos, 0.0, 1.0);
    vUv = aUv;
}
"""

    const val FRAGMENT = """
precision mediump float;
varying vec2 vUv;
uniform sampler2D uTex;
uniform float uAlpha;
uniform float uGain;
void main() {
    vec4 c = texture2D(uTex, vUv) * uAlpha;
    gl_FragColor = vec4(min(c.rgb * uGain, vec3(c.a)), c.a);
}
"""
}

/** Vẽ từng khung hình bằng OpenGL ES 2.0; phải gọi trên luồng đã makeCurrent. */
class GlFrameRenderer(private val width: Int, private val height: Int) {
    private var program = 0
    private var aPos = 0
    private var aUv = 0
    private var uTex = 0
    private var uAlpha = 0
    private var uGain = 0
    private val textures = HashMap<Int, Int>()
    private val overlays = HashMap<Int, Int>()
    private val texts = HashMap<Int, Int>()
    private var logoTexture = 0
    private val quad: FloatBuffer =
        ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    init {
        val vs = compile(GLES20.GL_VERTEX_SHADER, VideoShaders.VERTEX)
        val fs = compile(GLES20.GL_FRAGMENT_SHADER, VideoShaders.FRAGMENT)
        program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vs)
        GLES20.glAttachShader(program, fs)
        GLES20.glLinkProgram(program)
        val status = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        check(status[0] == GLES20.GL_TRUE) { "link: " + GLES20.glGetProgramInfoLog(program) }
        aPos = GLES20.glGetAttribLocation(program, "aPos")
        aUv = GLES20.glGetAttribLocation(program, "aUv")
        uTex = GLES20.glGetUniformLocation(program, "uTex")
        uAlpha = GLES20.glGetUniformLocation(program, "uAlpha")
        uGain = GLES20.glGetUniformLocation(program, "uGain")
    }

    private fun compile(type: Int, src: String): Int {
        val s = GLES20.glCreateShader(type)
        GLES20.glShaderSource(s, src)
        GLES20.glCompileShader(s)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] != GLES20.GL_TRUE) {
            val msg = GLES20.glGetShaderInfoLog(s)
            GLES20.glDeleteShader(s)
            error("shader: $msg")
        }
        return s
    }

    private fun newTexture(bitmap: Bitmap): Int {
        val id = IntArray(1)
        GLES20.glGenTextures(1, id, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        return id[0]
    }

    private fun deleteTexture(id: Int) {
        if (id != 0) GLES20.glDeleteTextures(1, intArrayOf(id), 0)
    }

    fun upload(item: Int, bitmap: Bitmap) {
        textures.remove(item)?.let { deleteTexture(it) }
        textures[item] = newTexture(bitmap)
    }

    fun drop(item: Int) {
        textures.remove(item)?.let { deleteTexture(it) }
        overlays.remove(item)?.let { deleteTexture(it) }
        texts.remove(item)?.let { deleteTexture(it) }
    }

    /** Hình phủ PNG của ô mẫu, đi cùng mục [item]: trượt và mờ theo ảnh. */
    fun uploadOverlay(item: Int, bitmap: Bitmap) {
        overlays.remove(item)?.let { deleteTexture(it) }
        overlays[item] = newTexture(bitmap)
    }

    /** Chữ của mục [item], chuyển động riêng, nằm trên cả khung viền. */
    fun uploadText(item: Int, bitmap: Bitmap) {
        texts.remove(item)?.let { deleteTexture(it) }
        texts[item] = newTexture(bitmap)
    }

    fun setLogo(overlay: Bitmap?) {
        deleteTexture(logoTexture)
        logoTexture = if (overlay != null) newTexture(overlay) else 0
    }

    private fun drawQuad(texture: Int, dest: NormRect, crop: NormRect, alpha: Float, gain: Float = 1f) {
        quad.position(0)
        quad.put(GlQuad.vertices(dest, crop))
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLES20.glUniform1i(uTex, 0)
        GLES20.glUniform1f(uAlpha, alpha)
        GLES20.glUniform1f(uGain, gain)
        quad.position(0)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, quad)
        quad.position(2)
        GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glEnableVertexAttribArray(aUv)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aUv)
    }

    fun draw(frame: FrameDraw) {
        GLES20.glViewport(0, 0, width, height)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(program)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        val full = NormRect(0f, 0f, 1f, 1f)
        for (layer in frame.layers) {
            val tex = textures[layer.item] ?: continue
            drawQuad(tex, layer.dest, layer.crop, layer.alpha, layer.gain)
            overlays[layer.item]?.let { drawQuad(it, layer.dest, full, layer.alpha) }
        }
        if (logoTexture != 0 && frame.logoAlpha > 0f) {
            drawQuad(logoTexture, full, full, frame.logoAlpha)
        }
        for (t in frame.texts) texts[t.item]?.let { drawQuad(it, t.dest, t.crop, t.alpha) }
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    fun release() {
        for (id in textures.values) deleteTexture(id)
        textures.clear()
        for (id in overlays.values) deleteTexture(id)
        overlays.clear()
        for (id in texts.values) deleteTexture(id)
        texts.clear()
        deleteTexture(logoTexture)
        logoTexture = 0
        if (program != 0) GLES20.glDeleteProgram(program)
        program = 0
    }
}
