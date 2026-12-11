package com.tetherlut.app.render

import android.opengl.GLES30
import com.tetherlut.edit.beauty.BeautyPlan
import com.tetherlut.edit.beauty.SkinMasks
import com.tetherlut.edit.beauty.WarpOp
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * GLSL ES 3.00 source of the beauty pass (global-constraints formulas 1, 3, 4), a port of `BeautyMath`, plus the
 * pure-Kotlin uniform packing. Plain strings only: no GL class is touched, so JVM unit tests can read it.
 *
 * Coordinates: the quad corner (0,0)..(1,1) is mapped to uPosRect (NDC) and to uTexRect, here in pixels of the
 * FULL image being rendered (uImageSize). A fragment is full-image pixel `floor(vTex)`, clamped to the image, so
 * an output region one pixel larger than the image repeats the edge pixels (what the color pass's clamp expects).
 * uSrc holds only a region of the image whose texel (0,0) is full-image pixel uSrcOrigin; every coordinate (warp
 * centres, mask lookups, the clamp to [0,W-1] x [0,H-1]) is computed in full-image pixels, as in `BeautyMath`:
 * displacement at the pixel centre (x+0.5, y+0.5), manual 4-texel bilinear source sampling in index coordinates,
 * M bilinear at u*mw-0.5 (hardware GL_LINEAR on the R8 mask), F nearest at floor(u*mw), 16 taps on the warped
 * image, whitening after smoothing; the RGBA8 target rounds to 8 bits.
 */
object BeautyShaderSource {
    /** Warp ops per image (= `WarpPlanner.MAX_OPS`); each takes two vec4 in uOps. */
    const val MAX_OPS = 64

    /** Per-face slider values in the shader (= `FaceAnalyzer.MAX_FACES`). */
    const val MAX_FACES = 6

    val VERTEX: String = ShaderSource.VERTEX

    val FRAGMENT: String = """
        #version 300 es
        precision highp float;
        precision highp int;
        precision highp sampler2D;

        in highp vec2 vTex;
        out vec4 fragColor;

        uniform sampler2D uSrc;
        uniform ivec2 uSrcOrigin;
        uniform ivec2 uImageSize;
        uniform vec4 uOps[${2 * MAX_OPS}];
        uniform int uOpCount;
        uniform int uHasSkin;
        uniform sampler2D uSkin;
        uniform sampler2D uFaceId;
        uniform float uSmoothAll;
        uniform float uWhitenAll;
        uniform float uSmoothFace[$MAX_FACES];
        uniform float uWhitenFace[$MAX_FACES];
        uniform float uRadius;

        const float SMOOTH_MAX = 0.85;
        const float WHITEN_GAIN = 0.18;
        const float WHITEN_BLUE = 0.04;
        const float SIGMA = 0.08;
        const float TAP_SHIFT_DEG = 22.5;

        // Source texel at full-image index g (g already inside the image).
        vec3 srcTexel(ivec2 g) {
            ivec2 t = clamp(g - uSrcOrigin, ivec2(0), textureSize(uSrc, 0) - 1);
            return texelFetch(uSrc, t, 0).rgb;
        }

        // Bilinear source sample at full-image index coordinates f, clamped to [0,W-1] x [0,H-1].
        vec3 bilinearSrc(vec2 f) {
            ivec2 maxI = uImageSize - 1;
            vec2 c = clamp(f, vec2(0.0), vec2(maxI));
            vec2 c0 = floor(c);
            ivec2 i0 = ivec2(c0);
            ivec2 i1 = min(i0 + 1, maxI);
            vec2 t = c - c0;
            vec3 a = srcTexel(i0);
            vec3 b = srcTexel(ivec2(i1.x, i0.y));
            vec3 cc = srcTexel(ivec2(i0.x, i1.y));
            vec3 d = srcTexel(i1);
            return (a + (b - a) * t.x) * (1.0 - t.y) + (cc + (d - cc) * t.x) * t.y;
        }

        // Formula 1: total displacement at continuous point p (pixels). Op i = uOps[2i] (c.x, c.y, R, kind)
        // and uOps[2i+1] (a or V.x, V.y, 0, 0); kind 0 = Scale, 1 = Move.
        vec2 displacement(vec2 p) {
            vec2 d = vec2(0.0);
            for (int i = 0; i < uOpCount; i++) {
                vec4 head = uOps[2 * i];
                vec4 tail = uOps[2 * i + 1];
                vec2 rel = p - head.xy;
                float r = length(rel);
                if (r >= head.z) continue;
                float q = r / head.z;
                float t = 1.0 - q * q;
                float wt = t * t;
                if (head.w < 0.5) {
                    d -= rel * tail.x * wt;
                } else {
                    d -= tail.xy * wt;
                }
            }
            return d;
        }

        // Warped image at full-image index g: source sampled at p + d(p), p = pixel centre.
        vec3 warped(ivec2 g) {
            if (uOpCount == 0) return srcTexel(g);
            vec2 p = vec2(g);
            return bilinearSrc(p + displacement(p + 0.5));
        }

        // Bilinear sample of the warped image at full-image index coordinates f, clamped.
        vec3 bilinearWarped(vec2 f) {
            ivec2 maxI = uImageSize - 1;
            vec2 c = clamp(f, vec2(0.0), vec2(maxI));
            vec2 c0 = floor(c);
            ivec2 i0 = ivec2(c0);
            ivec2 i1 = min(i0 + 1, maxI);
            vec2 t = c - c0;
            vec3 a = warped(i0);
            vec3 b = warped(ivec2(i1.x, i0.y));
            vec3 cc = warped(ivec2(i0.x, i1.y));
            vec3 d = warped(i1);
            return (a + (b - a) * t.x) * (1.0 - t.y) + (cc + (d - cc) * t.x) * t.y;
        }

        // Formula 3: 16 taps (8 at 0.5 rho, angle j*45; 8 at rho, angle j*45 + 22.5), weighted by color distance.
        vec3 smoothSkin(ivec2 g, vec3 c, float amount, float m) {
            vec2 p = vec2(g);
            vec3 s = c;
            float sw = 1.0;
            for (int n = 0; n < 16; n++) {
                float deg = float(n % 8) * 45.0 + (n < 8 ? 0.0 : TAP_SHIFT_DEG);
                float rr = n < 8 ? 0.5 : 1.0;
                float ang = radians(deg);
                vec2 o = vec2(rr * cos(ang), rr * sin(ang));
                vec3 tc = bilinearWarped(p + o * uRadius);
                vec3 dc = tc - c;
                float wt = exp(-dot(dc, dc) / (2.0 * SIGMA * SIGMA));
                s += wt * tc;
                sw += wt;
            }
            float k = SMOOTH_MAX * amount / 100.0 * m;
            return c + (s / sw - c) * k;
        }

        // Formula 4.
        vec3 whitenSkin(vec3 c, float amount, float m) {
            float t = amount / 100.0 * m;
            c += (1.0 - c) * WHITEN_GAIN * t;
            c.b += WHITEN_BLUE * t * (1.0 - c.b);
            return c;
        }

        void main() {
            ivec2 g = clamp(ivec2(floor(vTex)), ivec2(0), uImageSize - 1);
            vec3 c = warped(g);
            if (uHasSkin == 1) {
                vec2 uv = (vec2(g) + 0.5) / vec2(uImageSize);
                float m = texture(uSkin, uv).r;
                if (m > 0.0) {
                    ivec2 ms = textureSize(uFaceId, 0);
                    ivec2 cell = clamp(ivec2(floor(uv * vec2(ms))), ivec2(0), ms - 1);
                    int id = int(texelFetch(uFaceId, cell, 0).r * 255.0 + 0.5);
                    float smoothAmt = uSmoothAll;
                    float whitenAmt = uWhitenAll;
                    if (id >= 1 && id <= $MAX_FACES) {
                        smoothAmt = uSmoothFace[id - 1];
                        whitenAmt = uWhitenFace[id - 1];
                    }
                    if (smoothAmt != 0.0) c = smoothSkin(g, c, smoothAmt, m);
                    if (whitenAmt != 0.0) c = whitenSkin(c, whitenAmt, m);
                }
            }
            fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
        }
    """.trimIndent() + "\n"

    /** Ops (pixels) packed as uOps expects: per op (c.x, c.y, r, kind) then (a or v.x, v.y, 0, 0). */
    fun packOps(ops: List<WarpOp>): FloatArray {
        require(ops.size <= MAX_OPS) { "quá $MAX_OPS phép bóp lưới: ${ops.size}" }
        val out = FloatArray(ops.size * 8)
        ops.forEachIndexed { i, op ->
            val o = i * 8
            out[o] = op.c.x
            out[o + 1] = op.c.y
            out[o + 2] = op.r
            when (op) {
                is WarpOp.Scale -> out[o + 4] = op.a
                is WarpOp.Move -> {
                    out[o + 3] = 1f
                    out[o + 4] = op.v.x
                    out[o + 5] = op.v.y
                }
            }
        }
        return out
    }

    /**
     * [MAX_FACES] per-face values; faces without a value get [all], which is what `BeautyMath` uses for a face id
     * beyond its array. Faces past [MAX_FACES] (the analyzer never finds more) would fall back to [all].
     */
    fun faceValues(face: FloatArray, all: Float): FloatArray = FloatArray(MAX_FACES) { if (it < face.size) face[it] else all }
}

/** Uniform values of a [BeautyPlan] for a [imageW] x [imageH] image (controller ruling R1). Pure Kotlin. */
class BeautyUniforms(plan: BeautyPlan, val imageW: Int, val imageH: Int) {
    val ops: FloatArray = BeautyShaderSource.packOps(plan.pixelOps(imageW, imageH))
    val opCount: Int = ops.size / 8
    val hasSkin: Boolean = plan.masks != null && (
        plan.smoothAll != 0f || plan.whitenAll != 0f ||
            plan.smoothFace.any { it != 0f } || plan.whitenFace.any { it != 0f }
        )
    val smoothAll: Float = plan.smoothAll
    val whitenAll: Float = plan.whitenAll
    val smoothFace: FloatArray = BeautyShaderSource.faceValues(plan.smoothFace, plan.smoothAll)
    val whitenFace: FloatArray = BeautyShaderSource.faceValues(plan.whitenFace, plan.whitenAll)
    val radius: Float = plan.radiusPx(imageW, imageH)
}

/** [SkinMasks] uploaded as two R8 textures: skin (GL_LINEAR) and face id (GL_NEAREST). GL thread only. */
class GlSkinMasks private constructor(val skinTexture: Int, val faceIdTexture: Int) {
    fun delete() {
        GLES30.glDeleteTextures(2, intArrayOf(skinTexture, faceIdTexture), 0)
    }

    companion object {
        fun upload(m: SkinMasks): GlSkinMasks {
            require(m.w > 0 && m.h > 0 && m.skin.size == m.w * m.h && m.faceId.size == m.w * m.h) {
                "mặt nạ da sai kích thước"
            }
            while (GLES30.glGetError() != GLES30.GL_NO_ERROR) Unit // drop stale errors so the check below is ours
            val ids = IntArray(2)
            GLES30.glGenTextures(2, ids, 0)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
            uploadR8(ids[0], m.w, m.h, m.skin, GLES30.GL_LINEAR)
            uploadR8(ids[1], m.w, m.h, m.faceId, GLES30.GL_NEAREST)
            val err = GLES30.glGetError()
            if (err != GLES30.GL_NO_ERROR) {
                GLES30.glDeleteTextures(2, ids, 0)
                throw IllegalStateException("Tải mặt nạ da ${m.w}x${m.h} lên GPU lỗi (GL 0x${Integer.toHexString(err)})")
            }
            return GlSkinMasks(ids[0], ids[1])
        }

        private fun uploadR8(id: Int, w: Int, h: Int, data: ByteArray, filter: Int) {
            val buf = ByteBuffer.allocateDirect(w * h).order(ByteOrder.nativeOrder())
            buf.put(data, 0, w * h)
            buf.position(0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_R8, w, h, 0, GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, buf)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, filter)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, filter)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        }
    }
}

/** Compiled beauty program. Create, use and [release] only on the thread that owns the GL context. */
class BeautyShader {
    private val program: Int = try {
        ColorShader.linkProgram(BeautyShaderSource.VERTEX, BeautyShaderSource.FRAGMENT)
    } catch (e: IllegalStateException) {
        throw IllegalStateException("Shader làm đẹp: ${e.message}", e)
    }
    private val locPosRect = GLES30.glGetUniformLocation(program, "uPosRect")
    private val locTexRect = GLES30.glGetUniformLocation(program, "uTexRect")
    private val locSrc = GLES30.glGetUniformLocation(program, "uSrc")
    private val locSrcOrigin = GLES30.glGetUniformLocation(program, "uSrcOrigin")
    private val locImageSize = GLES30.glGetUniformLocation(program, "uImageSize")
    private val locOps = GLES30.glGetUniformLocation(program, "uOps")
    private val locOpCount = GLES30.glGetUniformLocation(program, "uOpCount")
    private val locHasSkin = GLES30.glGetUniformLocation(program, "uHasSkin")
    private val locSkin = GLES30.glGetUniformLocation(program, "uSkin")
    private val locFaceId = GLES30.glGetUniformLocation(program, "uFaceId")
    private val locSmoothAll = GLES30.glGetUniformLocation(program, "uSmoothAll")
    private val locWhitenAll = GLES30.glGetUniformLocation(program, "uWhitenAll")
    private val locSmoothFace = GLES30.glGetUniformLocation(program, "uSmoothFace")
    private val locWhitenFace = GLES30.glGetUniformLocation(program, "uWhitenFace")
    private val locRadius = GLES30.glGetUniformLocation(program, "uRadius")

    private val quad: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply {
            put(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
            position(0)
        }

    /**
     * Draws one quad into the currently bound framebuffer/viewport. [srcTexture] holds the image region whose
     * texel (0,0) is full-image pixel ([srcOriginX], [srcOriginY]); [masks] must be non-null when [u] has skin.
     * [posRect] = NDC (x0, y0, x1, y1) of quad corners (0,0) and (1,1); [texRect] = same corners in full-image pixels.
     */
    fun draw(
        srcTexture: Int,
        srcOriginX: Int,
        srcOriginY: Int,
        u: BeautyUniforms,
        masks: GlSkinMasks?,
        posRect: FloatArray,
        texRect: FloatArray,
    ) {
        val skin = u.hasSkin && masks != null
        GLES30.glUseProgram(program)
        GLES30.glUniform4fv(locPosRect, 1, posRect, 0)
        GLES30.glUniform4fv(locTexRect, 1, texRect, 0)
        GLES30.glUniform2i(locSrcOrigin, srcOriginX, srcOriginY)
        GLES30.glUniform2i(locImageSize, u.imageW, u.imageH)
        if (u.opCount > 0) GLES30.glUniform4fv(locOps, u.opCount * 2, u.ops, 0)
        GLES30.glUniform1i(locOpCount, u.opCount)
        GLES30.glUniform1i(locHasSkin, if (skin) 1 else 0)
        GLES30.glUniform1f(locSmoothAll, u.smoothAll)
        GLES30.glUniform1f(locWhitenAll, u.whitenAll)
        GLES30.glUniform1fv(locSmoothFace, BeautyShaderSource.MAX_FACES, u.smoothFace, 0)
        GLES30.glUniform1fv(locWhitenFace, BeautyShaderSource.MAX_FACES, u.whitenFace, 0)
        GLES30.glUniform1f(locRadius, u.radius)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, srcTexture)
        GLES30.glUniform1i(locSrc, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, if (skin) masks!!.skinTexture else 0)
        GLES30.glUniform1i(locSkin, 1)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, if (skin) masks!!.faceIdTexture else 0)
        GLES30.glUniform1i(locFaceId, 2)

        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, quad)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
    }

    fun release() {
        GLES30.glDeleteProgram(program)
    }
}
