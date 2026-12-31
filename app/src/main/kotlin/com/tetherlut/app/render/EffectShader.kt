package com.tetherlut.app.render

import android.opengl.GLES30
import com.tetherlut.edit.effects.EffectLow
import com.tetherlut.edit.effects.EffectSettings
import com.tetherlut.edit.effects.LocalMath.MAX_LOCALS
import com.tetherlut.edit.effects.LocalRaster
import com.tetherlut.edit.effects.LocalUniforms
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * GLSL ES 3.00 source of the effects stage (plan 5, "Công thức hiệu ứng", steps 1..9), a line-by-line port of
 * `EffectMath.apply`. Plain strings only (no GL class), so JVM unit tests can read it.
 *
 * Coordinates: like the color shader the quad corner (0,0)..(1,1) maps to [uPosRect] (NDC) and [uTexRect] (source
 * texels). The pixel's place in the FULL image is `uOrigin + floor(vTex)` (the host sets uOrigin so that texel
 * (0,0) of the drawn rect is the right full-image pixel), and `u = (x + 0.5) / uFull.x`, so the result does not
 * depend on how the image is cut into blocks. The low-resolution planes are RGBA32F textures read only with
 * `texelFetch` and blended by hand (the `samplePlane` convention: grid = u * size - 0.5, clamped to the edge), which
 * is what the CPU does: uLowA = background blur level 1 (rgb) + 1 - person (a), uLowB = background blur level 2,
 * uLowC = bloom (rgb) + halation (a), uLowD = local average luma for clarity (r) + haze level for dehaze (g).
 */
object EffectShaderSource {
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

    val FRAGMENT: String = """
        #version 300 es
        precision highp float;
        precision highp int;
        precision highp sampler2D;

        in highp vec2 vTex;
        out vec4 fragColor;

        uniform sampler2D uSrc;
        uniform sampler2D uLowA;
        uniform sampler2D uLowB;
        uniform sampler2D uLowC;
        uniform sampler2D uLowD;
        uniform int uHasBg;
        uniform int uHasBg2;
        uniform int uHasBloom;
        uniform int uHasHalo;
        uniform int uHasLocal;
        uniform int uHasHaze;
        uniform ivec2 uOrigin;
        uniform ivec2 uFull;

        uniform float uGrain;
        uniform float uVignette;
        uniform float uLightLeak;
        uniform float uBgBlur;
        uniform float uBloom;
        uniform float uHalation;
        uniform float uBw;
        uniform float uBwTone;
        uniform float uSplitAmount;
        uniform float uSplitShadowHue;
        uniform float uSplitHighlightHue;
        uniform float uClarity;
        uniform float uDehaze;
        uniform int uLocalCount;
        uniform int uLocalKind[4];
        uniform vec4 uLocalGeom[4];
        uniform float uLocalFeather[4];
        uniform int uLocalInvert[4];
        uniform vec4 uLocalAdj[4];
        uniform vec2 uLocalRot[4];
        uniform vec4 uLocalCol[4];
        uniform vec3 uLocalTone[4];
        uniform sampler2D uLocalTex;

        float luma(vec3 c) { return 0.2126 * c.r + 0.7152 * c.g + 0.0722 * c.b; }

        float smoothstepRef(float e0, float e1, float x) {
            float t = clamp((x - e0) / (e1 - e0), 0.0, 1.0);
            return t * t * (3.0 - 2.0 * t);
        }

        // Bilinear sample of a low plane at normalized (u, v): grid u * size - 0.5, clamped, by hand from texelFetch.
        vec4 sampleLow(sampler2D t, vec2 uv) {
            ivec2 sz = textureSize(t, 0);
            float x = clamp(uv.x * float(sz.x) - 0.5, 0.0, float(sz.x - 1));
            float y = clamp(uv.y * float(sz.y) - 0.5, 0.0, float(sz.y - 1));
            int x0 = int(floor(x));
            int y0 = int(floor(y));
            int x1 = min(x0 + 1, sz.x - 1);
            int y1 = min(y0 + 1, sz.y - 1);
            float tx = x - float(x0);
            float ty = y - float(y0);
            vec4 p00 = texelFetch(t, ivec2(x0, y0), 0);
            vec4 p10 = texelFetch(t, ivec2(x1, y0), 0);
            vec4 p01 = texelFetch(t, ivec2(x0, y1), 0);
            vec4 p11 = texelFetch(t, ivec2(x1, y1), 0);
            return (p00 + (p10 - p00) * tx) * (1.0 - ty) + (p01 + (p11 - p01) * tx) * ty;
        }

        // hue(h) - luma(hue(h)), hue(h) = clamp(|mod(h / 60 + (0, 4, 2), 6) - 3| - 1, 0, 1).
        vec3 hueTone(float h) {
            vec3 x = vec3(h / 60.0) + vec3(0.0, 4.0, 2.0);
            vec3 m = x - 6.0 * floor(x / 6.0);
            vec3 c = clamp(abs(m - 3.0) - 1.0, 0.0, 1.0);
            return c - luma(c);
        }

        // Weight 0..1 of local mask i at uv (LocalMath.weight): kind = LocalKind.ordinal.
        float localWeight(int i, vec2 uv, float aspect) {
            vec4 g = uLocalGeom[i];
            float w;
            float f = clamp(uLocalFeather[i], 0.01, 1.0);
            int kind = uLocalKind[i];
            if (kind == 5) {
                w = smoothstepRef(0.0, f, sampleLow(uLocalTex, uv - g.xy)[i]);
            } else if (kind == 0 || kind == 2 || kind == 3) {
                vec2 p = vec2((uv.x - g.x) * aspect, uv.y - g.y);
                vec2 r = uLocalRot[i];
                vec2 h = max(g.zw, vec2(${com.tetherlut.edit.effects.LocalMath.MIN_RADIUS}));
                vec2 d = vec2((r.x * p.x + r.y * p.y) / (h.x * aspect), (r.x * p.y - r.y * p.x) / h.y);
                float n;
                if (kind == 2) {
                    vec2 q = d * d;
                    q *= q;
                    n = sqrt(sqrt(sqrt(dot(q, q))));
                } else if (kind == 3) {
                    n = abs(d.x) + abs(d.y);
                } else {
                    n = length(d);
                }
                w = 1.0 - smoothstepRef(1.0 - f, 1.0, n);
            } else {
                vec2 p = vec2((uv.x - g.x) * aspect, uv.y - g.y);
                vec2 q = vec2((g.z - g.x) * aspect, g.w - g.y);
                float t = dot(p, q) / max(dot(q, q), 1e-6);
                w = kind == 4 ? 1.0 - smoothstepRef(1.0 - f, 1.0, abs(t)) : 1.0 - smoothstepRef(0.0, 1.0, t);
            }
            return uLocalInvert[i] == 1 ? 1.0 - w : w;
        }

        // LocalMath.apply; a = (exposure, contrast, saturation, warmth) / 100, k = (tint / 100, colour / 100, cos, sin of the hue turn).
        vec3 localApply(vec3 c, vec4 a, vec4 k, vec3 tone, float w) {
            if (w <= 0.0) return c;
            if (a.x != 0.0) c *= exp2(${com.tetherlut.edit.effects.LocalMath.EXPOSURE_STOPS} * a.x * w);
            if (a.y != 0.0) c = vec3(0.5) + (c - vec3(0.5)) * (1.0 + ${com.tetherlut.edit.effects.LocalMath.CONTRAST_GAIN} * a.y * w);
            if (a.z != 0.0) {
                float l = luma(c);
                c = vec3(l) + (c - vec3(l)) * (1.0 + a.z * w);
            }
            if (a.w != 0.0) c += vec3(${com.tetherlut.edit.effects.LocalMath.WARMTH_GAIN} * a.w * w, 0.0, -${com.tetherlut.edit.effects.LocalMath.WARMTH_GAIN} * a.w * w);
            if (k.x != 0.0) c += vec3(0.5, -1.0, 0.5) * (${com.tetherlut.edit.effects.LocalMath.TINT_GAIN} * k.x * w);
            if (k.w != 0.0 || k.z != 1.0) {
                float l = luma(c);
                vec3 turn = vec3(dot(c, vec3(-0.213, -0.715, 0.928)), dot(c, vec3(0.143, 0.140, -0.283)), dot(c, vec3(-0.787, 0.715, 0.072)));
                c += (vec3(l) + k.z * (c - vec3(l)) + k.w * turn - c) * w;
            }
            if (k.y != 0.0) {
                float l = luma(c);
                float m = 2.0 * clamp(l, 0.0, 1.0) - 1.0;
                c += (vec3(l) + tone * (${com.tetherlut.edit.effects.LocalMath.COLOR_CHROMA} * (1.0 - m * m)) - c) * (${com.tetherlut.edit.effects.LocalMath.COLOR_MIX} * k.y * w);
            }
            return c;
        }

        uint hashCell(int ix, int iy) {
            uint h = (uint(ix) * 0x8da6b343u) ^ (uint(iy) * 0xd8163841u);
            h ^= h >> 13u;
            h *= 0x5bd1e995u;
            h ^= h >> 15u;
            return h;
        }

        float cornerNoise(int ix, int iy) { return float(hashCell(ix, iy) & 65535u) / 65535.0 - 0.5; }

        float valueNoise(float gx, float gy) {
            int ix = int(floor(gx));
            int iy = int(floor(gy));
            float fx = gx - float(ix);
            float fy = gy - float(iy);
            float sx = fx * fx * (3.0 - 2.0 * fx);
            float sy = fy * fy * (3.0 - 2.0 * fy);
            float a = cornerNoise(ix, iy);
            float b = cornerNoise(ix + 1, iy);
            float c = cornerNoise(ix, iy + 1);
            float d = cornerNoise(ix + 1, iy + 1);
            float top = a + (b - a) * sx;
            float bot = c + (d - c) * sx;
            return top + (bot - top) * sy;
        }

        void main() {
            float sBg = uBgBlur / 100.0;
            float sBloom = uBloom / 100.0;
            float sHalo = uHalation / 100.0;
            float sBw = uBw / 100.0;
            float tone = uBwTone / 100.0;
            float split = uSplitAmount / 100.0;
            float sLeak = uLightLeak / 100.0;
            float sVig = uVignette / 100.0;
            float sGrain = uGrain / 100.0;
            float sClar = uClarity / 100.0;
            float sHaze = uDehaze / 100.0;

            ivec2 tp = ivec2(floor(vTex));
            ivec2 fp = uOrigin + tp;
            vec2 uv = (vec2(fp) + 0.5) / vec2(uFull);
            vec3 c = texelFetch(uSrc, clamp(tp, ivec2(0), textureSize(uSrc, 0) - 1), 0).rgb;

            // Step 0a: clarity, local contrast against the area average, strongest in the mid-tones.
            if (uHasLocal == 1 && sClar != 0.0) {
                float l = luma(c);
                float d = clamp(l - sampleLow(uLowD, uv).r, -${com.tetherlut.edit.effects.EffectMath.CLARITY_MAX_D}, ${com.tetherlut.edit.effects.EffectMath.CLARITY_MAX_D});
                float m = 2.0 * l - 1.0;
                c += vec3(${com.tetherlut.edit.effects.EffectMath.CLARITY_GAIN} * sClar * d * max(0.0, 1.0 - m * m));
            }

            // Step 0b: dehaze takes away the local haze level (dark channel); negative adds a light-grey veil.
            if (uHasHaze == 1 && sHaze > 0.0) {
                float k = min(0.9, ${com.tetherlut.edit.effects.EffectMath.DEHAZE_GAIN} * sHaze * sampleLow(uLowD, uv).g);
                c = (c - vec3(k)) / (1.0 - k);
            } else if (sHaze < 0.0) {
                c += (vec3(${com.tetherlut.edit.effects.EffectMath.HAZE_GREY}) - c) * (-sHaze * ${com.tetherlut.edit.effects.EffectMath.HAZE_LIFT});
            }

            // Step 0c: local adjustments, each mask in order, weighted by its shape at uv.
            if (uLocalCount > 0) {
                float aspect = float(uFull.x) / float(uFull.y);
                for (int i = 0; i < 4; i++) {
                    if (i >= uLocalCount) break;
                    c = localApply(c, uLocalAdj[i], uLocalCol[i], uLocalTone[i], localWeight(i, uv, aspect));
                }
            }

            // Step 1: background blur, B = s <= 0.5 ? B1 : mix(B1, B2, 2s - 1); c = mix(c, B, b * min(1, 2s)).
            if (uHasBg == 1 && sBg > 0.0) {
                vec4 a = sampleLow(uLowA, uv);
                vec3 bg = a.rgb;
                if (sBg > 0.5 && uHasBg2 == 1) {
                    vec3 bg2 = sampleLow(uLowB, uv).rgb;
                    bg += (bg2 - bg) * (2.0 * sBg - 1.0);
                }
                c += (bg - c) * (a.a * min(1.0, 2.0 * sBg));
            }

            // Step 2: bloom (screen blend of the blurred highlights).
            if (uHasBloom == 1 && sBloom > 0.0) {
                vec3 g = sampleLow(uLowC, uv).rgb;
                c = vec3(1.0) - (vec3(1.0) - c) * (vec3(1.0) - 0.9 * sBloom * g);
            }

            // Step 3: halation, red-orange glow around bright areas, less on pixels that are already bright.
            if (uHasHalo == 1 && sHalo > 0.0) {
                float h = sampleLow(uLowC, uv).a;
                float k = 0.7 * sHalo * h * (1.0 - smoothstepRef(0.75, 1.0, luma(c)));
                c = vec3(1.0) - (vec3(1.0) - c) * (vec3(1.0) - k * vec3(1.0, 0.32, 0.12));
            }

            // Step 4: black and white with a warm/cool tone in the mid-tones.
            if (sBw > 0.0) {
                float l = luma(c);
                float f = tone * 0.06 * (1.0 - abs(2.0 * l - 1.0));
                c += (vec3(l + f, l, l - f) - c) * sBw;
            }

            // Step 5: split toning.
            if (split > 0.0) {
                float l = luma(c);
                float wS = 1.0 - smoothstepRef(0.0, 0.55, l);
                float wH = smoothstepRef(0.45, 1.0, l);
                c += 0.12 * split * (wS * hueTone(uSplitShadowHue) + wH * hueTone(uSplitHighlightHue));
            }

            // Step 6: light leak, a warm blob in the top-left.
            if (sLeak > 0.0) {
                float a = uv.x / 0.35;
                float b = (uv.y - 0.25) / 0.6;
                float wt = exp(-(a * a + b * b));
                c = vec3(1.0) - (vec3(1.0) - c) * (vec3(1.0) - 0.85 * sLeak * wt * vec3(1.0, 0.5, 0.18));
            }

            // Step 7: vignette (> 0 darkens the corners, < 0 lightens them).
            if (sVig != 0.0) {
                float dx = 2.0 * uv.x - 1.0;
                float dy = 2.0 * uv.y - 1.0;
                float f = smoothstepRef(0.4, 1.0, sqrt((dx * dx + dy * dy) / 2.0));
                if (sVig > 0.0) {
                    c *= 1.0 - 0.65 * sVig * f;
                } else {
                    c += (vec3(1.0) - c) * (-sVig * 0.5 * f);
                }
            }

            // Step 8: film grain, value noise on cells of the full image, strongest in the mid-tones.
            if (sGrain > 0.0) {
                float cell = max(1.0, float(max(uFull.x, uFull.y)) / 1600.0);
                float l2 = 2.0 * luma(c) - 1.0;
                float amp = 0.12 * sGrain * (0.35 + 0.65 * (1.0 - l2 * l2));
                float n = valueNoise((float(fp.x) + 0.5) / cell, (float(fp.y) + 0.5) / cell) * amp;
                c += vec3(n);
            }

            // Step 9: clamp; the RGBA8 framebuffer rounds to 8 bits.
            fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
        }
    """.trimIndent() + "\n"
}

/**
 * The planes of an [EffectLow] as up to three RGBA32F NEAREST textures (see [EffectShaderSource]); missing planes
 * have texture id 0 and a false flag. GL thread only.
 */
class GlEffectLow private constructor(
    val texA: Int,
    val texB: Int,
    val texC: Int,
    val texD: Int,
    val hasBg: Boolean,
    val hasBg2: Boolean,
    val hasBloom: Boolean,
    val hasHalo: Boolean,
    val hasLocal: Boolean,
    val hasHaze: Boolean,
) {
    fun delete() {
        val ids = intArrayOf(texA, texB, texC, texD).filter { it != 0 }.toIntArray()
        if (ids.isNotEmpty()) GLES30.glDeleteTextures(ids.size, ids, 0)
    }

    companion object {
        fun upload(low: EffectLow): GlEffectLow {
            val w = low.w
            val h = low.h
            val ids = ArrayList<Int>()
            fun tex(fill: (FloatArray) -> Unit): Int {
                val data = FloatArray(w * h * 4)
                fill(data)
                val buf: FloatBuffer = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
                buf.put(data)
                buf.position(0)
                val id = IntArray(1)
                GLES30.glGenTextures(1, id, 0)
                ids += id[0]
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id[0])
                GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
                GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA32F, w, h, 0, GLES30.GL_RGBA, GLES30.GL_FLOAT, buf)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
                return id[0]
            }
            drainGlErrors()
            try {
                val bg1 = low.bg1
                val weight = low.bgWeight
                val hasBg = bg1 != null && weight != null
                val a = if (hasBg) tex { d ->
                    for (i in 0 until w * h) {
                        d[4 * i] = bg1!![3 * i]
                        d[4 * i + 1] = bg1[3 * i + 1]
                        d[4 * i + 2] = bg1[3 * i + 2]
                        d[4 * i + 3] = weight!![i]
                    }
                } else 0
                val bg2 = low.bg2
                val hasBg2 = hasBg && bg2 != null
                val b = if (hasBg2) tex { d ->
                    for (i in 0 until w * h) {
                        d[4 * i] = bg2!![3 * i]
                        d[4 * i + 1] = bg2[3 * i + 1]
                        d[4 * i + 2] = bg2[3 * i + 2]
                    }
                } else 0
                val bloom = low.bloom
                val halo = low.halo
                val c = if (bloom != null || halo != null) tex { d ->
                    for (i in 0 until w * h) {
                        if (bloom != null) {
                            d[4 * i] = bloom[3 * i]
                            d[4 * i + 1] = bloom[3 * i + 1]
                            d[4 * i + 2] = bloom[3 * i + 2]
                        }
                        if (halo != null) d[4 * i + 3] = halo[i]
                    }
                } else 0
                val local = low.local
                val haze = low.haze
                val dTex = if (local != null || haze != null) tex { d ->
                    for (i in 0 until w * h) {
                        if (local != null) d[4 * i] = local[i]
                        if (haze != null) d[4 * i + 1] = haze[i]
                    }
                } else 0
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
                val err = GLES30.glGetError()
                check(err == GLES30.GL_NO_ERROR) { "Tải bản nhỏ hiệu ứng lên GPU lỗi (GL 0x${Integer.toHexString(err)})" }
                return GlEffectLow(a, b, c, dTex, hasBg, hasBg2, bloom != null, halo != null, local != null, haze != null)
            } catch (e: Throwable) {
                if (ids.isNotEmpty()) GLES30.glDeleteTextures(ids.size, ids.toIntArray(), 0)
                throw e
            }
        }
    }
}

/** Compiled effects program. Create, use and [release] only on the thread that owns the GL context. */
class EffectShader {
    private val program: Int = ColorShader.linkProgram(EffectShaderSource.VERTEX, EffectShaderSource.FRAGMENT)
    private fun loc(name: String) = GLES30.glGetUniformLocation(program, name)
    private val locPosRect = loc("uPosRect")
    private val locTexRect = loc("uTexRect")
    private val locSrc = loc("uSrc")
    private val locLowA = loc("uLowA")
    private val locLowB = loc("uLowB")
    private val locLowC = loc("uLowC")
    private val locLowD = loc("uLowD")
    private val locHasBg = loc("uHasBg")
    private val locHasBg2 = loc("uHasBg2")
    private val locHasBloom = loc("uHasBloom")
    private val locHasHalo = loc("uHasHalo")
    private val locHasLocal = loc("uHasLocal")
    private val locHasHaze = loc("uHasHaze")
    private val locLocalCount = loc("uLocalCount")
    private val locLocalKind = loc("uLocalKind")
    private val locLocalGeom = loc("uLocalGeom")
    private val locLocalFeather = loc("uLocalFeather")
    private val locLocalInvert = loc("uLocalInvert")
    private val locLocalAdj = loc("uLocalAdj")
    private val locLocalRot = loc("uLocalRot")
    private val locLocalCol = loc("uLocalCol")
    private val locLocalTone = loc("uLocalTone")
    private val locLocalTex = loc("uLocalTex")

    /** Lưới vùng tự vẽ đang nằm trên GPU, và texture của nó. */
    private var drawn: LocalRaster? = null
    private var drawnTex = 0
    private val locOrigin = loc("uOrigin")
    private val locFull = loc("uFull")
    private val sliders: List<Pair<Int, (EffectSettings) -> Float>> = listOf(
        loc("uGrain") to { s -> s.grain },
        loc("uVignette") to { s -> s.vignette },
        loc("uLightLeak") to { s -> s.lightLeak },
        loc("uBgBlur") to { s -> s.bgBlur },
        loc("uBloom") to { s -> s.bloom },
        loc("uHalation") to { s -> s.halation },
        loc("uBw") to { s -> s.bw },
        loc("uBwTone") to { s -> s.bwTone },
        loc("uSplitAmount") to { s -> s.splitAmount },
        loc("uSplitShadowHue") to { s -> s.splitShadowHue },
        loc("uSplitHighlightHue") to { s -> s.splitHighlightHue },
        loc("uClarity") to { s -> s.clarity },
        loc("uDehaze") to { s -> s.dehaze },
    )

    private val quad: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply {
            put(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
            position(0)
        }

    /**
     * Draws one quad into the currently bound framebuffer/viewport. [srcTexture] is an RGBA8 texture of the adjusted
     * image (or a block of it); [posRect] = NDC corners, [texRect] = the same corners in source texels. The first
     * texel of [texRect] is the full-image pixel ([originX], [originY]) of the [fullW] x [fullH] image. [low] null =
     * no blur-based effects (background blur, bloom and halation are skipped).
     */
    fun draw(
        srcTexture: Int, low: GlEffectLow?, s: EffectSettings, originX: Int, originY: Int, fullW: Int, fullH: Int,
        posRect: FloatArray, texRect: FloatArray,
    ) {
        GLES30.glUseProgram(program)
        GLES30.glUniform4fv(locPosRect, 1, posRect, 0)
        GLES30.glUniform4fv(locTexRect, 1, texRect, 0)
        for ((l, get) in sliders) GLES30.glUniform1f(l, get(s))
        GLES30.glUniform2i(locOrigin, originX - texRect[0].toInt(), originY - texRect[1].toInt())
        GLES30.glUniform2i(locFull, fullW, fullH)
        GLES30.glUniform1i(locHasBg, if (low != null && low.hasBg && s.bgBlur > 0f) 1 else 0)
        GLES30.glUniform1i(locHasBg2, if (low != null && low.hasBg2) 1 else 0)
        GLES30.glUniform1i(locHasBloom, if (low != null && low.hasBloom && s.bloom > 0f) 1 else 0)
        GLES30.glUniform1i(locHasHalo, if (low != null && low.hasHalo && s.halation > 0f) 1 else 0)
        GLES30.glUniform1i(locHasLocal, if (low != null && low.hasLocal && s.clarity != 0f) 1 else 0)
        GLES30.glUniform1i(locHasHaze, if (low != null && low.hasHaze && s.dehaze > 0f) 1 else 0)
        setLocals(s, fullW, fullH)

        bind(0, srcTexture, locSrc)
        bind(1, low?.texA ?: 0, locLowA)
        bind(2, low?.texB ?: 0, locLowB)
        bind(3, low?.texC ?: 0, locLowC)
        bind(4, low?.texD ?: 0, locLowD)
        bind(5, drawnTex, locLocalTex)

        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, quad)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
    }

    /** Up to 4 local masks as uniform arrays (unused slots stay zero and are skipped by uLocalCount). */
    private fun setLocals(s: EffectSettings, fullW: Int, fullH: Int) {
        val ls = s.locals.take(MAX_LOCALS)
        GLES30.glUniform1i(locLocalCount, ls.size)
        if (ls.isEmpty()) return
        val kind = IntArray(MAX_LOCALS)
        val geom = FloatArray(4 * MAX_LOCALS)
        val feather = FloatArray(MAX_LOCALS)
        val invert = IntArray(MAX_LOCALS)
        val adj = FloatArray(4 * MAX_LOCALS)
        val rot = FloatArray(2 * MAX_LOCALS)
        val col = FloatArray(4 * MAX_LOCALS)
        val tone = FloatArray(3 * MAX_LOCALS)
        ls.forEachIndexed { i, m ->
            kind[i] = m.kind.ordinal
            geom[4 * i] = m.ax
            geom[4 * i + 1] = m.ay
            geom[4 * i + 2] = m.bx
            geom[4 * i + 3] = m.by
            feather[i] = m.feather
            invert[i] = if (m.invert) 1 else 0
            adj[4 * i] = m.exposure / 100f
            adj[4 * i + 1] = m.contrast / 100f
            adj[4 * i + 2] = m.saturation / 100f
            adj[4 * i + 3] = m.warmth / 100f
            LocalUniforms.of(m, rot, col, tone, i)
        }
        GLES30.glUniform1iv(locLocalKind, MAX_LOCALS, kind, 0)
        GLES30.glUniform4fv(locLocalGeom, MAX_LOCALS, geom, 0)
        GLES30.glUniform1fv(locLocalFeather, MAX_LOCALS, feather, 0)
        GLES30.glUniform1iv(locLocalInvert, MAX_LOCALS, invert, 0)
        GLES30.glUniform4fv(locLocalAdj, MAX_LOCALS, adj, 0)
        GLES30.glUniform2fv(locLocalRot, MAX_LOCALS, rot, 0)
        GLES30.glUniform4fv(locLocalCol, MAX_LOCALS, col, 0)
        GLES30.glUniform3fv(locLocalTone, MAX_LOCALS, tone, 0)
        LocalRaster.of(ls, fullW, fullH)?.let(::uploadDrawn)
    }

    /** Lưới chỉ đổi khi vẽ thêm nét, nên kéo thanh chỉnh không phải tải lại. */
    private fun uploadDrawn(r: LocalRaster) {
        if (r === drawn) return
        if (drawnTex == 0) {
            val ids = IntArray(1)
            GLES30.glGenTextures(1, ids, 0)
            drawnTex = ids[0]
        }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE5)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, drawnTex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        val buf = ByteBuffer.allocateDirect(r.rgba.size).order(ByteOrder.nativeOrder())
        buf.put(r.rgba).position(0)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, r.w, r.h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf)
        drawn = r
    }

    private fun bind(unit: Int, tex: Int, location: Int) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
        GLES30.glUniform1i(location, unit)
    }

    fun release() {
        if (drawnTex != 0) GLES30.glDeleteTextures(1, intArrayOf(drawnTex), 0)
        drawnTex = 0
        drawn = null
        GLES30.glDeleteProgram(program)
    }
}
