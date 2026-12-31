package com.tetherlut.app.render

import android.opengl.GLES30
import com.tetherlut.edit.beauty.BeautyPlan
import com.tetherlut.edit.beauty.SkinMasks
import com.tetherlut.edit.beauty.WarpOp
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

/**
 * GLSL ES 3.00 source of the beauty pass (global-constraints formulas 1, 3, 4), a port of `BeautyMath` split in two
 * programs (controller ruling R7), plus the pure-Kotlin uniform packing. Plain strings only: no GL class is
 * touched, so JVM unit tests can read it.
 *
 * - [WARP_FRAGMENT] (sub-pass A): the warped image, one displacement (times the person mask at p) + a manual
 *   4-texel bilinear source sample per pixel, written to an intermediate texture (RGBA16F when renderable, else RGBA8).
 * - [SKIN_FRAGMENT] (sub-pass B): smoothing + whitening, reading the warped image with manual `texelFetch` bilinear
 *   (or the source itself when there is no warp); it recomputes A's displacement to read M, F and the face weight at
 *   the pixel's SOURCE position q = p + d(p); written to the RGBA8 output, which rounds to 8 bits.
 *
 * Coordinates: the quad corner (0,0)..(1,1) is mapped to uPosRect (NDC) and to uTexRect, here in pixels of the
 * FULL image being rendered (uImageSize). A fragment is full-image pixel `floor(vTex)` clamped to the image, so an
 * output region larger than the image repeats the edge pixels. An input texture holds a region of the image whose
 * texel (0,0) is the full-image pixel uSrcOrigin / uWarpOrigin; every coordinate (warp centres, mask lookups, the
 * clamp to [0,W-1] x [0,H-1]) is computed in full-image pixels as in `BeautyMath`: displacement at the pixel centre
 * (x+0.5, y+0.5), bilinear in index coordinates, M / face weight / person bilinear at u*mw-0.5 (hardware GL_LINEAR
 * on the R8 masks), F nearest at floor(u*mw), 16 taps on the warped image, whitening after smoothing.
 */
object BeautyShaderSource {
    /** Warp ops per image (= `WarpPlanner.MAX_OPS`); each takes two vec4 in uOps. */
    const val MAX_OPS = 64

    /** Per-face slider values in the shader (= `FaceAnalyzer.MAX_FACES`). */
    const val MAX_FACES = 6

    /**
     * The 16 smoothing tap offsets (dx, dy) in units of rho, computed exactly as `BeautyMath` does (8 at 0.5 and
     * angle j*45 degrees, 8 at 1.0 and angle j*45 + 22.5), so the shader's constants are the CPU's floats.
     */
    val TAPS: FloatArray = FloatArray(32).also { t ->
        for (n in 0 until 16) {
            val j = n % 8
            val a = if (n < 8) j * 45.0 else j * 45.0 + 22.5
            val r = if (n < 8) 0.5 else 1.0
            t[2 * n] = (r * cos(a * PI / 180)).toFloat()
            t[2 * n + 1] = (r * sin(a * PI / 180)).toFloat()
        }
    }

    val VERTEX: String = ShaderSource.VERTEX

    /**
     * Formula 1 in GLSL, shared by both programs so sub-pass B recomputes exactly sub-pass A's displacement (for the
     * source-position mask lookups) instead of storing it in a second render target.
     */
    private val DISPLACEMENT_GLSL: String = """
        // Formula 1: total displacement at continuous point p (pixels), before the person factor. Op i = uOps[2i]
        // (c.x, c.y, R, kind) and uOps[2i+1] (a or V.x, V.y, 0, 0); kind 0 = Scale, 1 = Move.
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
    """.trimIndent().prependIndent("        ")

    val WARP_FRAGMENT: String = """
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
        uniform sampler2D uPerson;
        uniform int uHasPerson;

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

$DISPLACEMENT_GLSL

        void main() {
            ivec2 g = clamp(ivec2(floor(vTex)), ivec2(0), uImageSize - 1);
            vec2 p = vec2(g);
            // Only the person is warped: d(p) scaled by the person mask at p (1 without masks).
            float person = 1.0;
            if (uHasPerson != 0) person = texture(uPerson, (p + 0.5) / vec2(uImageSize)).r;
            // Source sampled at p + d(p), d evaluated at the pixel centre.
            fragColor = vec4(bilinearSrc(p + displacement(p + 0.5) * person), 1.0);
        }
    """.trimIndent() + "\n"

    val SKIN_FRAGMENT: String = """
        #version 300 es
        precision highp float;
        precision highp int;
        precision highp sampler2D;

        in highp vec2 vTex;
        out vec4 fragColor;

        uniform sampler2D uWarp;
        uniform ivec2 uWarpOrigin;
        uniform ivec2 uImageSize;
        uniform vec4 uOps[${2 * MAX_OPS}];
        uniform int uOpCount;
        uniform sampler2D uPerson;
        uniform sampler2D uSkin;
        uniform sampler2D uFaceId;
        uniform sampler2D uFaceWeight;
        uniform float uSmoothAll;
        uniform float uWhitenAll;
        uniform float uSmoothFace[$MAX_FACES];
        uniform float uWhitenFace[$MAX_FACES];
        uniform float uRadius;

        const float SMOOTH_MAX = 0.85;
        const float WHITEN_GAIN = 0.18;
        const float WHITEN_BLUE = 0.04;
        const float SIGMA = 0.08;
        // 8 taps at 0.5 rho (angle j*45), 8 at rho (angle j*45 + 22.5); same floats as BeautyMath.
        const vec2 TAPS[16] = vec2[16](
            ${(0 until 16).joinToString(",\n            ") { "vec2(${TAPS[2 * it]}, ${TAPS[2 * it + 1]})" }}
        );

        // Warped-image texel at full-image index g (g already inside the image).
        vec3 warpTexel(ivec2 g) {
            ivec2 t = clamp(g - uWarpOrigin, ivec2(0), textureSize(uWarp, 0) - 1);
            return texelFetch(uWarp, t, 0).rgb;
        }

        // Bilinear sample of the warped image at full-image index coordinates f, clamped.
        vec3 bilinearWarp(vec2 f) {
            ivec2 maxI = uImageSize - 1;
            vec2 c = clamp(f, vec2(0.0), vec2(maxI));
            vec2 c0 = floor(c);
            ivec2 i0 = ivec2(c0);
            ivec2 i1 = min(i0 + 1, maxI);
            vec2 t = c - c0;
            vec3 a = warpTexel(i0);
            vec3 b = warpTexel(ivec2(i1.x, i0.y));
            vec3 cc = warpTexel(ivec2(i0.x, i1.y));
            vec3 d = warpTexel(i1);
            return (a + (b - a) * t.x) * (1.0 - t.y) + (cc + (d - cc) * t.x) * t.y;
        }

$DISPLACEMENT_GLSL

        // Formula 3: 16 taps weighted by color distance.
        vec3 smoothSkin(ivec2 g, vec3 c, float amount, float m) {
            vec2 p = vec2(g);
            vec3 s = c;
            float sw = 1.0;
            for (int n = 0; n < 16; n++) {
                vec3 tc = bilinearWarp(p + TAPS[n] * uRadius);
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
            vec3 c = warpTexel(g);
            vec2 p = vec2(g);
            // The masks belong to the source pixel shown here, q = p + d(p) (sub-pass A's displacement).
            vec2 d = vec2(0.0);
            if (uOpCount > 0) d = displacement(p + 0.5) * texture(uPerson, (p + 0.5) / vec2(uImageSize)).r;
            vec2 uv = (p + d + 0.5) / vec2(uImageSize);
            float m = texture(uSkin, uv).r;
            float fw = texture(uFaceWeight, uv).r; // read in uniform control flow
            if (m > 0.0) {
                ivec2 ms = textureSize(uFaceId, 0);
                ivec2 cell = clamp(ivec2(floor(uv * vec2(ms))), ivec2(0), ms - 1);
                int id = int(texelFetch(uFaceId, cell, 0).r * 255.0 + 0.5);
                float smoothAmt = uSmoothAll;
                float whitenAmt = uWhitenAll;
                if (id >= 1 && id <= $MAX_FACES) {
                    // Feathered per-face value: all + (face - all) * weight.
                    smoothAmt = uSmoothAll + (uSmoothFace[id - 1] - uSmoothAll) * fw;
                    whitenAmt = uWhitenAll + (uWhitenFace[id - 1] - uWhitenAll) * fw;
                }
                if (smoothAmt != 0.0) c = smoothSkin(g, c, smoothAmt, m);
                if (whitenAmt != 0.0) c = whitenSkin(c, whitenAmt, m);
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

    /** The plan has masks: they must be uploaded ([GlSkinMasks]) for the person factor of the warp, too. */
    val hasMasks: Boolean = plan.masks != null
    val hasSkin: Boolean = plan.masks != null && (
        plan.smoothAll != 0f || plan.whitenAll != 0f ||
            plan.smoothFace.any { it != 0f } || plan.whitenFace.any { it != 0f }
        )
    val smoothAll: Float = plan.smoothAll
    val whitenAll: Float = plan.whitenAll
    val smoothFace: FloatArray = BeautyShaderSource.faceValues(plan.smoothFace, plan.smoothAll)
    val whitenFace: FloatArray = BeautyShaderSource.faceValues(plan.whitenFace, plan.whitenAll)
    val radius: Float = plan.radiusPx(imageW, imageH)

    /**
     * Pixels the warped image must extend past sub-pass B's output on each side: B's bilinear taps reach
     * floor(p - rho) .. floor(p + rho) + 1, i.e. ceil(rho) + 1. Within `BeautyPlan.marginPx` by construction.
     */
    val warpPad: Int = ceil(radius).toInt() + 1
}

/**
 * [SkinMasks] uploaded as four R8 textures: skin, face weight and person (GL_LINEAR) and face id (GL_NEAREST).
 * GL thread only.
 */
class GlSkinMasks private constructor(
    val skinTexture: Int,
    val faceIdTexture: Int,
    val faceWeightTexture: Int,
    val personTexture: Int,
) {
    fun delete() {
        GLES30.glDeleteTextures(4, intArrayOf(skinTexture, faceIdTexture, faceWeightTexture, personTexture), 0)
    }

    companion object {
        fun upload(m: SkinMasks): GlSkinMasks {
            val n = m.w * m.h
            require(
                m.w > 0 && m.h > 0 && m.skin.size == n && m.faceId.size == n && m.faceWeight.size == n &&
                    m.person.size == n,
            ) { "mặt nạ da sai kích thước" }
            drainGlErrors() // drop stale errors so the check below is ours
            val ids = IntArray(4)
            GLES30.glGenTextures(4, ids, 0)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
            uploadR8(ids[0], m.w, m.h, m.skin, GLES30.GL_LINEAR)
            uploadR8(ids[1], m.w, m.h, m.faceId, GLES30.GL_NEAREST)
            uploadR8(ids[2], m.w, m.h, m.faceWeight, GLES30.GL_LINEAR)
            uploadR8(ids[3], m.w, m.h, m.person, GLES30.GL_LINEAR)
            val err = GLES30.glGetError()
            if (err != GLES30.GL_NO_ERROR) {
                GLES30.glDeleteTextures(4, ids, 0)
                throw IllegalStateException("Tải mặt nạ da ${m.w}x${m.h} lên GPU lỗi (GL 0x${Integer.toHexString(err)})")
            }
            return GlSkinMasks(ids[0], ids[1], ids[2], ids[3])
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

/** The two compiled beauty programs. Create, use and [release] only on the thread that owns the GL context. */
class BeautyShader {
    private val warpProgram: Int = link("bóp lưới", BeautyShaderSource.WARP_FRAGMENT)
    private val skinProgram: Int = try {
        link("mịn/trắng da", BeautyShaderSource.SKIN_FRAGMENT)
    } catch (e: Exception) {
        GLES30.glDeleteProgram(warpProgram)
        throw e
    }

    private val wPosRect = GLES30.glGetUniformLocation(warpProgram, "uPosRect")
    private val wTexRect = GLES30.glGetUniformLocation(warpProgram, "uTexRect")
    private val wSrc = GLES30.glGetUniformLocation(warpProgram, "uSrc")
    private val wSrcOrigin = GLES30.glGetUniformLocation(warpProgram, "uSrcOrigin")
    private val wImageSize = GLES30.glGetUniformLocation(warpProgram, "uImageSize")
    private val wOps = GLES30.glGetUniformLocation(warpProgram, "uOps")
    private val wOpCount = GLES30.glGetUniformLocation(warpProgram, "uOpCount")
    private val wPerson = GLES30.glGetUniformLocation(warpProgram, "uPerson")
    private val wHasPerson = GLES30.glGetUniformLocation(warpProgram, "uHasPerson")

    private val sPosRect = GLES30.glGetUniformLocation(skinProgram, "uPosRect")
    private val sTexRect = GLES30.glGetUniformLocation(skinProgram, "uTexRect")
    private val sWarp = GLES30.glGetUniformLocation(skinProgram, "uWarp")
    private val sWarpOrigin = GLES30.glGetUniformLocation(skinProgram, "uWarpOrigin")
    private val sImageSize = GLES30.glGetUniformLocation(skinProgram, "uImageSize")
    private val sOps = GLES30.glGetUniformLocation(skinProgram, "uOps")
    private val sOpCount = GLES30.glGetUniformLocation(skinProgram, "uOpCount")
    private val sPerson = GLES30.glGetUniformLocation(skinProgram, "uPerson")
    private val sSkin = GLES30.glGetUniformLocation(skinProgram, "uSkin")
    private val sFaceId = GLES30.glGetUniformLocation(skinProgram, "uFaceId")
    private val sFaceWeight = GLES30.glGetUniformLocation(skinProgram, "uFaceWeight")
    private val sSmoothAll = GLES30.glGetUniformLocation(skinProgram, "uSmoothAll")
    private val sWhitenAll = GLES30.glGetUniformLocation(skinProgram, "uWhitenAll")
    private val sSmoothFace = GLES30.glGetUniformLocation(skinProgram, "uSmoothFace")
    private val sWhitenFace = GLES30.glGetUniformLocation(skinProgram, "uWhitenFace")
    private val sRadius = GLES30.glGetUniformLocation(skinProgram, "uRadius")

    private val quad: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply {
            put(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
            position(0)
        }

    /**
     * Sub-pass A into the bound framebuffer/viewport: the warped image. [srcTexture] texel (0,0) is full-image pixel
     * ([srcOriginX], [srcOriginY]). [posRect] = NDC of quad corners (0,0) and (1,1); [texRect] = same in full-image px.
     * [masks] (required when the plan has masks) gives the person factor; null = 1 everywhere.
     */
    fun drawWarp(
        srcTexture: Int,
        srcOriginX: Int,
        srcOriginY: Int,
        u: BeautyUniforms,
        masks: GlSkinMasks?,
        posRect: FloatArray,
        texRect: FloatArray,
    ) {
        GLES30.glUseProgram(warpProgram)
        GLES30.glUniform4fv(wPosRect, 1, posRect, 0)
        GLES30.glUniform4fv(wTexRect, 1, texRect, 0)
        GLES30.glUniform2i(wSrcOrigin, srcOriginX, srcOriginY)
        GLES30.glUniform2i(wImageSize, u.imageW, u.imageH)
        if (u.opCount > 0) GLES30.glUniform4fv(wOps, u.opCount * 2, u.ops, 0)
        GLES30.glUniform1i(wOpCount, u.opCount)
        GLES30.glUniform1i(wHasPerson, if (masks != null) 1 else 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, masks?.personTexture ?: 0)
        GLES30.glUniform1i(wPerson, 1)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, srcTexture)
        GLES30.glUniform1i(wSrc, 0)
        drawQuad()
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
    }

    /**
     * Sub-pass B into the bound framebuffer/viewport: smoothing + whitening of [warpTexture] (the warped image, or the
     * source when there is no warp), whose texel (0,0) is full-image pixel ([warpOriginX], [warpOriginY]). The masks
     * are read at each pixel's source position (the warp ops are recomputed here).
     */
    fun drawSkin(
        warpTexture: Int,
        warpOriginX: Int,
        warpOriginY: Int,
        u: BeautyUniforms,
        masks: GlSkinMasks,
        posRect: FloatArray,
        texRect: FloatArray,
    ) {
        GLES30.glUseProgram(skinProgram)
        GLES30.glUniform4fv(sPosRect, 1, posRect, 0)
        GLES30.glUniform4fv(sTexRect, 1, texRect, 0)
        GLES30.glUniform2i(sWarpOrigin, warpOriginX, warpOriginY)
        GLES30.glUniform2i(sImageSize, u.imageW, u.imageH)
        if (u.opCount > 0) GLES30.glUniform4fv(sOps, u.opCount * 2, u.ops, 0)
        GLES30.glUniform1i(sOpCount, u.opCount)
        GLES30.glUniform1f(sSmoothAll, u.smoothAll)
        GLES30.glUniform1f(sWhitenAll, u.whitenAll)
        GLES30.glUniform1fv(sSmoothFace, BeautyShaderSource.MAX_FACES, u.smoothFace, 0)
        GLES30.glUniform1fv(sWhitenFace, BeautyShaderSource.MAX_FACES, u.whitenFace, 0)
        GLES30.glUniform1f(sRadius, u.radius)
        val units = intArrayOf(warpTexture, masks.skinTexture, masks.faceIdTexture, masks.faceWeightTexture, masks.personTexture)
        val locations = intArrayOf(sWarp, sSkin, sFaceId, sFaceWeight, sPerson)
        for (i in units.indices) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + i)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, units[i])
            GLES30.glUniform1i(locations[i], i)
        }
        drawQuad()
        for (i in units.indices.reversed()) {
            if (i == 0) continue
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + i)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
    }

    fun release() {
        GLES30.glDeleteProgram(warpProgram)
        GLES30.glDeleteProgram(skinProgram)
    }

    private fun drawQuad() {
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, quad)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(0)
    }

    private companion object {
        fun link(name: String, fragment: String): Int = try {
            ColorShader.linkProgram(BeautyShaderSource.VERTEX, fragment)
        } catch (e: IllegalStateException) {
            throw IllegalStateException("Shader làm đẹp ($name): ${e.message}", e)
        }
    }
}

/** True when the context can render to RGBA16F (`EXT_color_buffer_half_float` or `EXT_color_buffer_float`). */
internal fun halfFloatRenderable(): Boolean {
    val ext = GLES30.glGetString(GLES30.GL_EXTENSIONS) ?: return false
    return ext.split(' ').any { it == "GL_EXT_color_buffer_half_float" || it == "GL_EXT_color_buffer_float" }
}

/**
 * Runs the beauty sub-passes over a full-image region into an RGBA8 output texture, keeping its render targets
 * (grown, never shrunk) between runs until [deleteTargets]. One instance per GL context; GL thread only.
 * The warp intermediate is RGBA16F when [halfFloat] (checked once per context with [halfFloatRenderable]) and
 * the framebuffer accepts it, else RGBA8; the choice is logged.
 */
class BeautyPasses(private val shader: BeautyShader, halfFloat: Boolean, private val log: (String) -> Unit) {
    private var warpFormat = if (halfFloat) GLES30.GL_RGBA16F else GLES30.GL_RGBA8
    private val outTex = IntArray(1)
    private val outFbo = IntArray(1)
    private var outW = 0
    private var outH = 0
    private val warpTex = IntArray(1)
    private val warpFbo = IntArray(1)
    private var warpW = 0
    private var warpH = 0

    init {
        log(
            "GPU làm đẹp: lớp bóp lưới trung gian " +
                if (halfFloat) "RGBA16F" else "RGBA8 (không có EXT_color_buffer_half_float/EXT_color_buffer_float)",
        )
    }

    /**
     * Renders full-image pixels [x, x+w) x [y, y+h) of [u] (outside the image the edge pixels repeat) into output
     * texels (0,0)..(w,h) and returns the output texture. [srcTexture] texel (0,0) is full-image pixel
     * ([srcOriginX], [srcOriginY]) and must cover the region grown by `BeautyPlan.marginPx` (clamped to the image).
     * [masks] is required when the plan has masks ([BeautyUniforms.hasMasks]: skin values and the warp's person
     * factor). Leaves the output framebuffer bound.
     */
    fun run(
        u: BeautyUniforms,
        masks: GlSkinMasks?,
        srcTexture: Int,
        srcOriginX: Int,
        srcOriginY: Int,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
    ): Int {
        require(!u.hasMasks || masks != null) { "thiếu mặt nạ da" }
        ensureOutput(w, h)
        val pos = floatArrayOf(-1f, -1f, 1f, 1f)
        val outRect = floatArrayOf(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat())
        if (u.opCount > 0 && masks != null && u.hasSkin) {
            // A: warped image over the output region grown by warpPad, then B reads it.
            val p = u.warpPad
            ensureWarp(w + 2 * p, h + 2 * p)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, warpFbo[0])
            GLES30.glViewport(0, 0, w + 2 * p, h + 2 * p)
            val warpRect = floatArrayOf((x - p).toFloat(), (y - p).toFloat(), (x + w + p).toFloat(), (y + h + p).toFloat())
            shader.drawWarp(srcTexture, srcOriginX, srcOriginY, u, masks, pos, warpRect)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, outFbo[0])
            GLES30.glViewport(0, 0, w, h)
            shader.drawSkin(warpTex[0], x - p, y - p, u, masks, pos, outRect)
        } else {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, outFbo[0])
            GLES30.glViewport(0, 0, w, h)
            if (masks != null && u.hasSkin) {
                shader.drawSkin(srcTexture, srcOriginX, srcOriginY, u, masks, pos, outRect) // no warp: B reads the source
            } else {
                shader.drawWarp(srcTexture, srcOriginX, srcOriginY, u, masks, pos, outRect) // warp only: A writes the output
            }
        }
        return outTex[0]
    }

    /** Deletes the targets and the shader programs. */
    fun release() {
        deleteTargets()
        shader.release()
    }

    fun deleteTargets() {
        deleteTarget(outTex, outFbo)
        deleteTarget(warpTex, warpFbo)
        outW = 0
        outH = 0
        warpW = 0
        warpH = 0
    }

    private fun ensureOutput(w: Int, h: Int) {
        if (outTex[0] != 0 && outW >= w && outH >= h) return
        val nw = maxOf(w, outW)
        val nh = maxOf(h, outH)
        deleteTarget(outTex, outFbo)
        createRenderTarget(nw, nh, outTex, outFbo)
        outW = nw
        outH = nh
    }

    private fun ensureWarp(w: Int, h: Int) {
        if (warpTex[0] != 0 && warpW >= w && warpH >= h) return
        val nw = maxOf(w, warpW)
        val nh = maxOf(h, warpH)
        deleteTarget(warpTex, warpFbo)
        try {
            createRenderTarget(nw, nh, warpTex, warpFbo, warpFormat)
        } catch (e: IllegalStateException) {
            if (warpFormat == GLES30.GL_RGBA8) throw e
            deleteTarget(warpTex, warpFbo)
            drainGlErrors()
            log("GPU làm đẹp: RGBA16F không dựng được (${e.message}), dùng RGBA8")
            warpFormat = GLES30.GL_RGBA8
            createRenderTarget(nw, nh, warpTex, warpFbo, warpFormat)
        }
        warpW = nw
        warpH = nh
    }

    private fun deleteTarget(tex: IntArray, fbo: IntArray) {
        if (fbo[0] != 0) GLES30.glDeleteFramebuffers(1, fbo, 0)
        if (tex[0] != 0) GLES30.glDeleteTextures(1, tex, 0)
        fbo[0] = 0
        tex[0] = 0
    }
}
