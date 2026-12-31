package com.tetherlut.app.render

import android.graphics.Bitmap
import android.opengl.GLES30
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.render.HslBand
import com.tetherlut.edit.render.HslMath
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * GLSL ES 3.00 source of the color pipeline (color-formulas.md, steps 1..9), a line-by-line port of
 * `ColorMath`. Plain strings only: no GL class is touched, so JVM unit tests can read it.
 *
 * Coordinates: the quad corner (0,0)..(1,1) is mapped to [uPosRect] (NDC) and to [uTexRect] (source texel
 * units). Each fragment reads texel `floor(vTex)`; the 3x3 neighborhood is clamped to the source texture.
 */
object ShaderSource {
    /** "u" + camelCase of the enum name: LUT_STRENGTH -> uLutStrength. */
    fun uniformName(a: Adjust): String =
        "u" + a.name.lowercase().split('_').joinToString("") { part -> part.replaceFirstChar { it.uppercase() } }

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

    private fun hslArray(pick: (HslBand) -> Adjust): String =
        "float[8](" + HslBand.entries.joinToString(", ") { uniformName(pick(it)) + " / 100.0" } + ")"

    private val HSL_CENTERS: String =
        "float[8](" + HslBand.entries.joinToString(", ") { "${it.centerDeg}" } + ")"

    val FRAGMENT: String = """
        #version 300 es
        precision highp float;
        precision highp int;
        precision highp sampler2D;
        precision highp sampler3D;

        in highp vec2 vTex;
        out vec4 fragColor;

        uniform sampler2D uSrc;
        uniform sampler3D uLut;
        uniform int uHasLut;
        uniform float uLutSize;
        uniform vec3 uLutDomainMin;
        uniform vec3 uLutDomainMax;

        ${Adjust.color.joinToString("\n        ") { "uniform float ${uniformName(it)};" }}

        float luma(vec3 c) { return 0.2126 * c.r + 0.7152 * c.g + 0.0722 * c.b; }

        float smoothstepRef(float e0, float e1, float x) {
            float t = clamp((x - e0) / (e1 - e0), 0.0, 1.0);
            return t * t * (3.0 - 2.0 * t);
        }

        float srgbToLinear(float v) { return v <= 0.04045 ? v / 12.92 : pow((v + 0.055) / 1.055, 2.4); }

        float linearToSrgb(float v) { return v <= 0.0031308 ? v * 12.92 : 1.055 * pow(v, 1.0 / 2.4) - 0.055; }

        // Step 7b helpers: HSL (port of HslMath).
        float hueDeg(vec3 c, float mx, float ch) {
            float h;
            if (mx == c.r) { float x = (c.g - c.b) / ch; h = x - 6.0 * floor(x / 6.0); }
            else if (mx == c.g) { h = (c.b - c.r) / ch + 2.0; }
            else { h = (c.r - c.g) / ch + 4.0; }
            return h * 60.0;
        }

        vec3 hsvChroma(float h, float ch, float mx) {
            float hp = h / 60.0;
            float x = ch * (1.0 - abs(hp - 2.0 * floor(hp / 2.0) - 1.0));
            vec3 c;
            if (hp < 1.0) c = vec3(ch, x, 0.0);
            else if (hp < 2.0) c = vec3(x, ch, 0.0);
            else if (hp < 3.0) c = vec3(0.0, ch, x);
            else if (hp < 4.0) c = vec3(0.0, x, ch);
            else if (hp < 5.0) c = vec3(x, 0.0, ch);
            else c = vec3(ch, 0.0, x);
            return c + (mx - ch);
        }

        vec3 applyHsl(vec3 c, float hh[8], float hs[8], float hl[8]) {
            float centers[8] = $HSL_CENTERS;
            float mx = max(c.r, max(c.g, c.b));
            float mn = min(c.r, min(c.g, c.b));
            float ch = mx - mn;
            if (ch <= 1e-5) return c;
            float h = hueDeg(c, mx, ch);
            int i = 7;
            for (int k = 0; k < 7; k++) {
                if (h >= centers[k] && h < centers[k + 1]) i = k;
            }
            float c0 = centers[i];
            float c1 = i == 7 ? 360.0 : centers[i + 1];
            float t = clamp((h - c0) / (c1 - c0), 0.0, 1.0);
            float wl = 0.5 + 0.5 * cos(${Math.PI} * t);
            float wr = 1.0 - wl;
            int j = i == 7 ? 0 : i + 1;
            float st = clamp(ch / ${HslMath.CHROMA_FULL}, 0.0, 1.0);
            float strength = st * st * (3.0 - 2.0 * st);
            float dh = (wl * hh[i] + wr * hh[j]) * strength;
            float ds = (wl * hs[i] + wr * hs[j]) * strength;
            float dl = (wl * hl[i] + wr * hl[j]) * strength;
            if (dh != 0.0) {
                float nh = h + dh * ${HslMath.MAX_SHIFT_DEG};
                nh -= 360.0 * floor(nh / 360.0);
                c = hsvChroma(nh, ch, mx);
            }
            float g = luma(c);
            return (g + (c - g) * (1.0 + ds)) * (1.0 + ${HslMath.LUM_GAIN} * dl);
        }

        vec3 fetchClamped(ivec2 p, ivec2 maxP) { return texelFetch(uSrc, clamp(p, ivec2(0), maxP), 0).rgb; }

        void main() {
            float nr = uNoiseReduction / 100.0;
            float sharpGain = 1.0 + uSharpness / 100.0 * 1.5;
            float expMul = exp2(uExposure / 50.0);
            float temp = uTemperature / 100.0;
            float tint = uTint / 100.0;
            float contrast = uContrast / 100.0;
            float shadows = uShadows / 100.0;
            float highlights = uHighlights / 100.0;
            float saturation = uSaturation / 100.0;
            float vibrance = uVibrance / 100.0;
            float lutStrength = uLutStrength / 100.0;

            // Step 1a: center pixel and edge-clamped 3x3 mean.
            ivec2 maxP = textureSize(uSrc, 0) - 1;
            ivec2 p = clamp(ivec2(floor(vTex)), ivec2(0), maxP);
            vec3 sum = vec3(0.0);
            for (int dy = -1; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    sum += fetchClamped(p + ivec2(dx, dy), maxP);
                }
            }
            vec3 blur = sum / 9.0;
            vec3 c = fetchClamped(p, maxP);

            // Step 1b: noise gate and sharpening on the detail layer.
            vec3 d = c - blur;
            if (nr > 0.0) {
                d *= smoothstepRef(0.0, nr * 0.08, abs(luma(d)));
            }
            d *= sharpGain;
            c = blur + d;

            // Step 2: exposure + white balance in linear light.
            vec3 l = vec3(srgbToLinear(c.r), srgbToLinear(c.g), srgbToLinear(c.b)) * expMul;
            l.r *= 1.0 + 0.1 * temp;
            l.b *= 1.0 - 0.1 * temp;
            l.g *= 1.0 - 0.1 * tint;
            l = max(l, 0.0);
            c = vec3(linearToSrgb(l.r), linearToSrgb(l.g), linearToSrgb(l.b));

            // Step 3: contrast.
            c = (c - 0.5) * (1.0 + contrast) + 0.5;

            // Step 4: shadows / highlights.
            float L = luma(c);
            c += shadows * 0.25 * (1.0 - smoothstepRef(0.0, 0.5, L)) + highlights * 0.25 * smoothstepRef(0.5, 1.0, L);

            // Step 5: saturation.
            float g = luma(c);
            c = g + (c - g) * (1.0 + saturation);

            // Step 6: vibrance.
            float s = max(c.r, max(c.g, c.b)) - min(c.r, min(c.g, c.b));
            float g2 = luma(c);
            c = g2 + (c - g2) * (1.0 + vibrance * (1.0 - s));

            // Step 7: clamp.
            c = clamp(c, 0.0, 1.0);

            // Step 7b: HSL per color band, then clamp again.
            float hh[8] = ${hslArray { it.hue }};
            float hs[8] = ${hslArray { it.sat }};
            float hl[8] = ${hslArray { it.lum }};
            bool hslOn = false;
            for (int k = 0; k < 8; k++) {
                if (hh[k] != 0.0 || hs[k] != 0.0 || hl[k] != 0.0) hslOn = true;
            }
            if (hslOn) {
                c = clamp(applyHsl(c, hh, hs, hl), 0.0, 1.0);
            }

            // Step 8: LUT (domain normalization, hardware trilinear on an N^3 grid).
            if (uHasLut == 1) {
                vec3 u = clamp((c - uLutDomainMin) / (uLutDomainMax - uLutDomainMin), 0.0, 1.0);
                vec3 coord = (u * (uLutSize - 1.0) + 0.5) / uLutSize;
                vec3 lut = texture(uLut, coord).rgb;
                c = clamp(c + (lut - c) * lutStrength, 0.0, 1.0);
            }

            // Step 9: the RGBA8 framebuffer rounds to 8 bits.
            fragColor = vec4(c, 1.0);
        }
    """.trimIndent() + "\n"
}

/**
 * Uploads an ARGB_8888 bitmap as a GL_RGBA8 texture (not sRGB: the shader does its own gamma), NEAREST, clamped.
 * Bitmap row 0 (top) becomes texel row 0, which the shader reads with texelFetch. GL thread only.
 */
internal fun createSourceTexture(bitmap: Bitmap): Int {
    val argb = if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap else bitmap.copy(Bitmap.Config.ARGB_8888, false)
    val buf = ByteBuffer.allocateDirect(argb.width * argb.height * 4).order(ByteOrder.nativeOrder())
    argb.copyPixelsToBuffer(buf) // ARGB_8888 memory layout is R, G, B, A bytes
    buf.position(0)
    if (argb !== bitmap) argb.recycle()

    val ids = IntArray(1)
    GLES30.glGenTextures(1, ids, 0)
    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[0])
    GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
    GLES30.glTexImage2D(
        GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, bitmap.width, bitmap.height, 0,
        GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf,
    )
    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    return ids[0]
}

/**
 * Creates a NEAREST texture of [w] x [h] ([format], default RGBA8) attached to a new framebuffer, which is left
 * bound; the names go to [tex] and [fbo] (so the caller can delete them even if the completeness check throws).
 * GL thread only.
 */
internal fun createRenderTarget(w: Int, h: Int, tex: IntArray, fbo: IntArray, format: Int = GLES30.GL_RGBA8) {
    GLES30.glGenTextures(1, tex, 0)
    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[0])
    GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, format, w, h)
    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    GLES30.glGenFramebuffers(1, fbo, 0)
    GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo[0])
    GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, tex[0], 0)
    val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
    check(status == GLES30.GL_FRAMEBUFFER_COMPLETE) {
        "FBO ${w}x$h không hoàn chỉnh (0x${Integer.toHexString(status)})"
    }
}

/**
 * Clears the GL error flags: reads glGetError until GL_NO_ERROR, at most [max] times (a lost context can keep
 * reporting an error). Returns the number of errors read. GL thread only.
 */
internal fun drainGlErrors(max: Int = 16): Int {
    var n = 0
    while (n < max && GLES30.glGetError() != GLES30.GL_NO_ERROR) n++
    return n
}

/** Compiled color program. Create, use and [release] only on the thread that owns the GL context. */
class ColorShader {
    private val program: Int = linkProgram(ShaderSource.VERTEX, ShaderSource.FRAGMENT)
    private val adjustLocations: Map<Adjust, Int> =
        Adjust.color.associateWith { GLES30.glGetUniformLocation(program, ShaderSource.uniformName(it)) }
    private val locPosRect = GLES30.glGetUniformLocation(program, "uPosRect")
    private val locTexRect = GLES30.glGetUniformLocation(program, "uTexRect")
    private val locSrc = GLES30.glGetUniformLocation(program, "uSrc")
    private val locLut = GLES30.glGetUniformLocation(program, "uLut")
    private val locHasLut = GLES30.glGetUniformLocation(program, "uHasLut")
    private val locLutSize = GLES30.glGetUniformLocation(program, "uLutSize")
    private val locDomainMin = GLES30.glGetUniformLocation(program, "uLutDomainMin")
    private val locDomainMax = GLES30.glGetUniformLocation(program, "uLutDomainMax")

    private val quad: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply {
            put(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
            position(0)
        }

    /**
     * Draws one quad into the currently bound framebuffer/viewport.
     * [posRect] = NDC (x0, y0, x1, y1) of quad corners (0,0) and (1,1); [texRect] = same corners in source texels.
     */
    fun draw(srcTexture: Int, lut: GlLut?, p: EditParams, posRect: FloatArray, texRect: FloatArray) {
        GLES30.glUseProgram(program)
        GLES30.glUniform4fv(locPosRect, 1, posRect, 0)
        GLES30.glUniform4fv(locTexRect, 1, texRect, 0)
        for ((a, loc) in adjustLocations) GLES30.glUniform1f(loc, p[a])

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, srcTexture)
        GLES30.glUniform1i(locSrc, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lut?.textureId ?: 0)
        GLES30.glUniform1i(locLut, 1)
        if (lut != null) {
            GLES30.glUniform1i(locHasLut, 1)
            GLES30.glUniform1f(locLutSize, lut.size.toFloat())
            GLES30.glUniform3fv(locDomainMin, 1, lut.domainMin, 0)
            GLES30.glUniform3fv(locDomainMax, 1, lut.domainMax, 0)
        } else {
            GLES30.glUniform1i(locHasLut, 0)
        }

        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, quad)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
    }

    fun release() {
        GLES30.glDeleteProgram(program)
    }

    /** Compile/link helpers, shared with [BeautyShader]. GL thread only. */
    internal companion object {
        fun compile(type: Int, source: String): Int {
            val shader = GLES30.glCreateShader(type)
            check(shader != 0) { "glCreateShader thất bại (lỗi GL 0x${Integer.toHexString(GLES30.glGetError())})" }
            GLES30.glShaderSource(shader, source)
            GLES30.glCompileShader(shader)
            val status = IntArray(1)
            GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) {
                val log = GLES30.glGetShaderInfoLog(shader)
                GLES30.glDeleteShader(shader)
                val kind = if (type == GLES30.GL_VERTEX_SHADER) "vertex" else "fragment"
                throw IllegalStateException("Biên dịch $kind shader lỗi: $log")
            }
            return shader
        }

        fun linkProgram(vertexSource: String, fragmentSource: String): Int {
            val vs = compile(GLES30.GL_VERTEX_SHADER, vertexSource)
            val fs = try {
                compile(GLES30.GL_FRAGMENT_SHADER, fragmentSource)
            } catch (e: Exception) {
                GLES30.glDeleteShader(vs)
                throw e
            }
            val program = GLES30.glCreateProgram()
            GLES30.glAttachShader(program, vs)
            GLES30.glAttachShader(program, fs)
            GLES30.glLinkProgram(program)
            GLES30.glDeleteShader(vs)
            GLES30.glDeleteShader(fs)
            val status = IntArray(1)
            GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, status, 0)
            if (status[0] == 0) {
                val log = GLES30.glGetProgramInfoLog(program)
                GLES30.glDeleteProgram(program)
                throw IllegalStateException("Liên kết shader program lỗi: $log")
            }
            return program
        }
    }
}
