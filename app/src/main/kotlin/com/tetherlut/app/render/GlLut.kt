package com.tetherlut.app.render

import android.opengl.GLES30
import com.tetherlut.edit.lut.CubeLut
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A [CubeLut] uploaded as a 3D texture (GL_RGB16F, x = R, y = G, z = B, GL_LINEAR). GL thread only. */
class GlLut private constructor(
    val textureId: Int,
    val size: Int,
    val domainMin: FloatArray,
    val domainMax: FloatArray,
) {
    fun delete() {
        GLES30.glDeleteTextures(1, intArrayOf(textureId), 0)
    }

    companion object {
        fun upload(lut: CubeLut): GlLut {
            val n = lut.size
            require(lut.data.size >= n * n * n * 3) { "dữ liệu LUT thiếu" }
            val buf = ByteBuffer.allocateDirect(n * n * n * 3 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            buf.put(lut.data, 0, n * n * n * 3)
            buf.position(0)

            while (GLES30.glGetError() != GLES30.GL_NO_ERROR) Unit // drop stale errors so the check below is ours
            val ids = IntArray(1)
            GLES30.glGenTextures(1, ids, 0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, ids[0])
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
            // .cube order (R fastest, then G, then B) is exactly the 3D texel order (x, then y, then z).
            GLES30.glTexImage3D(
                GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGB16F, n, n, n, 0, GLES30.GL_RGB, GLES30.GL_FLOAT, buf,
            )
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_R, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, 0)
            val err = GLES30.glGetError()
            if (err != GLES30.GL_NO_ERROR) {
                GLES30.glDeleteTextures(1, ids, 0)
                throw IllegalStateException("Tải LUT ${n}³ lên GPU lỗi (GL 0x${Integer.toHexString(err)})")
            }
            return GlLut(ids[0], n, lut.domainMin.copyOf(), lut.domainMax.copyOf())
        }
    }
}
