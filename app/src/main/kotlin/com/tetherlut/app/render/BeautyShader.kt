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
import kotlin.math.max
import kotlin.math.sin

/**
 * GLSL ES 3.00 source of the beauty pass (global-constraints formulas 1, 3-7), a port of `BeautyMath` split in two
 * programs (controller ruling R7), plus the pure-Kotlin uniform packing. Plain strings only: no GL class is
 * touched, so JVM unit tests can read it.
 *
 * - [WARP_FRAGMENT] (sub-pass A): the warped image, one inverse mapping (formula 5) + a manual 16-texel Catmull-Rom
 *   source sample per pixel, written to an intermediate texture (RGBA16F when renderable, else RGBA8).
 * - [SKIN_FRAGMENT] (sub-pass B): smoothing + whitening, then clothes smoothing, reading the warped image with manual
 *   `texelFetch` bilinear (or the source itself when there is no warp); it recomputes A's displacement to read M, F,
 *   the face weight and the clothes mask at the pixel's SOURCE position q = p + d(p); written to the RGBA8 output,
 *   which rounds to 8 bits. Clothes smoothing (formula 7) is the last step of B: its 16 taps read the warped image
 *   (like the skin taps) and its centre colour is the colour AFTER skin smoothing/whitening, as in `BeautyMath`.
 *
 * Inverse mapping (formula 5), in `sourceDisplacement`: p -> p1 = legInverse(p) (y only) -> d = sum(ops)(p1) *
 * person(p1) * (1 - restore(p1)) -> d.y += p1.y - p.y; the source position is q = p + d. The ops live in an RGBA32F
 * texture (2 texels per op: (c.x, c.y, R, kind) and (a or V.x, V.y, 0, 0), up to [MAX_OPS]) and the restore dots in a
 * second RGBA32F texture (1 texel (c.x, c.y, r, 0) per dot, up to [MAX_RESTORES]); both are read with `texelFetch`
 * and both loops are bounded by the actual count uniforms.
 *
 * Coordinates: the quad corner (0,0)..(1,1) is mapped to uPosRect (NDC) and to uTexRect, here in pixels of the
 * FULL image being rendered (uImageSize). A fragment is full-image pixel `floor(vTex)` clamped to the image, so an
 * output region larger than the image repeats the edge pixels. An input texture holds a region of the image whose
 * texel (0,0) is the full-image pixel uSrcOrigin / uWarpOrigin; every coordinate (warp centres, restore dots, the
 * leg remap's y0/ya/H, mask lookups, the clamp to [0,W-1] x [0,H-1]) is computed in full-image pixels as in
 * `BeautyMath`, so tiles are bit-compatible with the whole image: displacement at the pixel centre (x+0.5, y+0.5),
 * bilinear in index coordinates, M / face weight / person / clothes bilinear at u*mw-0.5 (hardware GL_LINEAR on the
 * R8 masks), F nearest at floor(u*mw), 16 taps on the warped image, whitening after smoothing.
 */
object BeautyShaderSource {
    /** Warp ops per image (R2: face 64 + body 128 + push strokes 64); each takes two texels of the ops texture. */
    const val MAX_OPS = 256

    /** Restore dots per image (= `BeautyPlanner.MAX_RESTORES`), one texel each. */
    const val MAX_RESTORES = 256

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

    /** Uniforms of the inverse mapping, declared by both programs. */
    private const val MAPPING_UNIFORMS: String = """
        uniform sampler2D uOpsTex;     // RGBA32F, 2 texels per op
        uniform sampler2D uRestoreTex; // RGBA32F, 1 texel per restore dot
        uniform int uOpCount;
        uniform int uRestoreCount;
        uniform vec4 uLeg;             // (y0, ya, f, H) in pixels of the full image; uHasLeg = 0 without a leg remap
        uniform int uHasLeg;
        uniform sampler2D uPerson;
        uniform int uHasPerson;"""

    /**
     * Formulas 1, 4 and 5 in GLSL, shared by both programs so sub-pass B recomputes exactly sub-pass A's displacement
     * (for the source-position mask lookups) instead of storing it in a second render target.
     */
    private val MAPPING_GLSL: String = """
        // Formula 4 inverse (y only): output y -> intermediate y. y1 = y0 + (ya - y0) f.
        float legInverse(float y) {
            float y0 = uLeg.x;
            float ya = uLeg.y;
            float f = uLeg.z;
            float hh = uLeg.w;
            float y1 = y0 + (ya - y0) * f;
            if (y < y0) return y;
            if (y < y1) return y0 + (y - y0) / f;
            if (hh - y1 <= 0.0) return y;
            return ya + (y - y1) * (hh - ya) / (hh - y1);
        }

        // restore(p) = min(1, sum of w(|p - c_j|, r_j)) over the dots of uRestoreTex.
        float restoreAt(vec2 p) {
            float s = 0.0;
            for (int i = 0; i < uRestoreCount; i++) {
                vec4 dotj = texelFetch(uRestoreTex, ivec2(i, 0), 0);
                float r = length(p - dotj.xy);
                if (r >= dotj.z) continue;
                float q = r / dotj.z;
                float t = 1.0 - q * q;
                s += t * t;
            }
            return min(1.0, s);
        }

        // Formula 1: total displacement at continuous point p (pixels), before the person factor. Op i = texels
        // 2i (c.x, c.y, R, kind) and 2i+1 (a or V.x, V.y, 0, 0) of uOpsTex; kind 0 = Scale, 1 = Move, +2 = gated
        // (face and body ops: only the person moves; push strokes are not gated). Returns the free ops' sum; the gated ops' sum goes to [gated].
        vec2 displacement(vec2 p, out vec2 gated) {
            vec2 d = vec2(0.0);
            gated = vec2(0.0);
            for (int i = 0; i < uOpCount; i++) {
                vec4 head = texelFetch(uOpsTex, ivec2(2 * i, 0), 0);
                vec2 rel = p - head.xy;
                float r = length(rel);
                if (r >= head.z) continue;
                vec4 tail = texelFetch(uOpsTex, ivec2(2 * i + 1, 0), 0);   // only after the radius test
                float q = r / head.z;
                float t = 1.0 - q * q;
                float wt = t * t;
                float kind = head.w;
                vec2 dv = vec2(0.0);
                if (kind > 1.5) kind -= 2.0;
                if (kind < 0.5) {
                    dv = rel * tail.x * wt;
                } else {
                    dv = tail.xy * wt;
                }
                if (head.w > 1.5) gated -= dv; else d -= dv;
            }
            return d;
        }

        // Formula 5: displacement of the output pixel with index coordinates p (centre c = p + 0.5); source q = p + d.
        vec2 sourceDisplacement(vec2 p) {
            vec2 c = p + 0.5;
            float shift = 0.0;
            if (uHasLeg != 0) {
                float p1y = legInverse(c.y);
                shift = p1y - c.y;
                c.y = p1y;
            }
            vec2 d = vec2(0.0);
            if (uOpCount > 0) {
                // Face and body ops move only the person (person read at p1), push strokes move everything;
                // the restore dots take the warp away.
                float f = 1.0;
                if (uHasPerson != 0) f = texture(uPerson, c / vec2(uImageSize)).r;
                vec2 g;
                d = displacement(c, g);
                d += g * f;
                // restore only scales d: skip its loop where nothing moves (same result).
                if (uRestoreCount > 0 && d != vec2(0.0)) d *= 1.0 - restoreAt(c);
            }
            d.y += shift;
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
$MAPPING_UNIFORMS

        // Source texel at full-image index g (g already inside the image).
        vec3 srcTexel(ivec2 g) {
            ivec2 t = clamp(g - uSrcOrigin, ivec2(0), textureSize(uSrc, 0) - 1);
            return texelFetch(uSrc, t, 0).rgb;
        }

        // Catmull-Rom weights of the taps at -1, 0, 1, 2 for fraction t (BeautyMath.cubicWeight).
        vec4 cubicWeights(float t) {
            return vec4(
                ((-0.5 * t + 1.0) * t - 0.5) * t,
                (1.5 * t - 2.5) * t * t + 1.0,
                ((-1.5 * t + 2.0) * t + 0.5) * t,
                (0.5 * t - 0.5) * t * t
            );
        }

        // Catmull-Rom source sample at full-image index coordinates f, position and taps clamped to the image, result to
        // 0..1. Bilinear here softened every moved area. A whole-pixel position (nothing moved) is one exact fetch.
        vec3 cubicSrc(vec2 f) {
            ivec2 maxI = uImageSize - 1;
            vec2 c = clamp(f, vec2(0.0), vec2(maxI));
            vec2 c0 = floor(c);
            ivec2 i0 = ivec2(c0);
            vec2 t = c - c0;
            if (t == vec2(0.0)) return srcTexel(i0);
            vec4 wx = cubicWeights(t.x);
            vec4 wy = cubicWeights(t.y);
            vec3 s = vec3(0.0);
            for (int j = 0; j < 4; j++) {
                for (int i = 0; i < 4; i++) {
                    s += srcTexel(clamp(i0 + ivec2(i - 1, j - 1), ivec2(0), maxI)) * (wx[i] * wy[j]);
                }
            }
            return clamp(s, 0.0, 1.0);
        }

$MAPPING_GLSL

        void main() {
            ivec2 g = clamp(ivec2(floor(vTex)), ivec2(0), uImageSize - 1);
            vec2 p = vec2(g);
            // Source sampled at p + d(p), d evaluated at the pixel centre (formula 5).
            fragColor = vec4(cubicSrc(p + sourceDisplacement(p)), 1.0);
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
$MAPPING_UNIFORMS
        uniform sampler2D uSkin;
        uniform sampler2D uFaceId;
        uniform sampler2D uFaceWeight;
        uniform sampler2D uClothesMask;
        uniform float uSmoothAll;
        uniform float uWhitenAll;
        uniform float uSmoothFace[$MAX_FACES];
        uniform float uWhitenFace[$MAX_FACES];
        uniform float uEvenAll;
        uniform float uEvenFace[$MAX_FACES];
        uniform float uEvenRadius;    // bán kính lấy màu da xung quanh, điểm ảnh
        uniform float uRadius;
        uniform float uClothes;       // s = CLOTHES_SMOOTH / 100, 0 = off
        uniform float uClothesRadius; // rho_c in pixels
        uniform sampler2D uTeeth;
        uniform sampler2D uEyes;
        uniform int uHasFeatures;
        uniform float uTeethAll;
        uniform float uEyesAll;
        uniform float uTeethFace[$MAX_FACES];
        uniform float uEyesFace[$MAX_FACES];

        const float SMOOTH_MAX = 0.95;
        const float FINE = ${com.tetherlut.edit.beauty.BeautyMath.FINE};
        const float FINE_SIGMA = 0.1;
        const float TEXTURE_KEEP = ${com.tetherlut.edit.beauty.BeautyMath.TEXTURE_KEEP};
        const float EVEN_SIGMA = ${com.tetherlut.edit.beauty.BeautyMath.EVEN_SIGMA};
        const float EVEN_MAX = ${com.tetherlut.edit.beauty.BeautyMath.EVEN_MAX};
        const float WHITEN_GAIN = 0.18;
        const float WHITEN_BLUE = 0.04;
        const float SIGMA = 0.08;
        const float CLOTHES_SIGMA = 0.05;
        const float CLOTHES_GAIN = 0.6;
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

$MAPPING_GLSL

        // Edge-preserving mean of the 16 taps (on the warped image) around pixel g, taps at rho pixels, range weight
        // exp(-|tap - c|^2 / (2 sigma^2)) against the centre colour c (weight 1).
        vec3 bilateralMean(ivec2 g, vec3 c, float rho, float sigma) {
            vec2 p = vec2(g);
            vec3 s = c;
            float sw = 1.0;
            for (int n = 0; n < 16; n++) {
                vec3 tc = bilinearWarp(p + TAPS[n] * rho);
                vec3 dc = tc - c;
                float wt = exp(-dot(dc, dc) / (2.0 * sigma * sigma));
                s += wt * tc;
                sw += wt;
            }
            return s / sw;
        }

        // Formula 3, bản giữ vân da: nền mịn (rho) + chi tiết nhỏ c - mean(rho * FINE) giữ lại TEXTURE_KEEP.
        vec3 smoothSkin(ivec2 g, vec3 c, float amount, float m) {
            float k = SMOOTH_MAX * amount / 100.0 * m;
            vec3 base = bilateralMean(g, c, uRadius, SIGMA);
            vec3 fine = bilateralMean(g, c, uRadius * FINE, FINE_SIGMA);
            return c + (base + (c - fine) * TEXTURE_KEEP - c) * k;
        }

        // Formula 4.
        vec3 whitenSkin(vec3 c, float amount, float m) {
            float t = amount / 100.0 * m;
            c += (1.0 - c) * WHITEN_GAIN * t;
            c.b += WHITEN_BLUE * t * (1.0 - c.b);
            return c;
        }

        float luma3(vec3 c) { return 0.2126 * c.r + 0.7152 * c.g + 0.0722 * c.b; }

        // Đều màu da (BeautyMath.skinTone): lục và lam theo màu da xung quanh, đỏ giữ nguyên.
        vec3 evenSkin(ivec2 g, vec2 uv, vec3 c, float amount, float m) {
            vec2 p = vec2(g);
            vec3 s = c;
            float sw = 1.0;
            for (int n = 0; n < 16; n++) {
                vec2 o = TAPS[n] * uEvenRadius;
                float tm = textureLod(uSkin, uv + o / vec2(uImageSize), 0.0).r;
                vec3 tc = bilinearWarp(p + o);
                vec3 dc = tc - c;
                float wt = tm * tm * exp(-dot(dc, dc) / (2.0 * EVEN_SIGMA * EVEN_SIGMA));
                s += wt * tc;
                sw += wt;
            }
            s /= sw;
            if (s.r <= ${com.tetherlut.edit.beauty.BeautyMath.EVEN_MIN_RED}) return c;
            c.gb += (s.gb * (c.r / s.r) - c.gb) * (EVEN_MAX * amount / 100.0 * m);
            return c;
        }

        // Trắng răng (FeatureMath.teeth).
        vec3 teethFix(vec3 c, float amount, float m) {
            float t = amount / 100.0 * m;
            float gate = smoothstep(0.25, 0.5, luma3(c)) * (1.0 - smoothstep(0.08, 0.2, c.r - c.g));
            float k = t * gate;
            if (k <= 0.0) return c;
            float y = max(0.0, (c.r + c.g) * 0.5 - c.b);
            c.b += y * ${com.tetherlut.edit.beauty.FeatureMath.TEETH_YELLOW} * k;
            float g = luma3(c);
            c = g + (c - g) * (1.0 - ${com.tetherlut.edit.beauty.FeatureMath.TEETH_DESAT} * k);
            c += (1.0 - c) * ${com.tetherlut.edit.beauty.FeatureMath.TEETH_LIFT} * k;
            return c;
        }

        // Sáng mắt (FeatureMath.eyes).
        vec3 eyeFix(vec3 c, float amount, float m) {
            float t = amount / 100.0 * m;
            if (t <= 0.0) return c;
            float white = smoothstep(0.35, 0.65, luma3(c));
            c += (1.0 - c) * ${com.tetherlut.edit.beauty.FeatureMath.EYE_WHITE_LIFT} * t * white;
            float red = max(0.0, c.r - (c.g + c.b) * 0.5);
            c.r -= red * ${com.tetherlut.edit.beauty.FeatureMath.EYE_RED} * t * white;
            float iris = 1.0 - white;
            float g = luma3(c);
            return (g + (c - g) * (1.0 + ${com.tetherlut.edit.beauty.FeatureMath.EYE_IRIS_SAT} * t * iris)) * (1.0 + ${com.tetherlut.edit.beauty.FeatureMath.EYE_IRIS_LIFT} * t * iris);
        }

        void main() {
            ivec2 g = clamp(ivec2(floor(vTex)), ivec2(0), uImageSize - 1);
            vec3 c = warpTexel(g);
            vec2 p = vec2(g);
            // The masks belong to the source pixel shown here, q = p + d(p) (sub-pass A's displacement).
            vec2 d = sourceDisplacement(p);
            vec2 uv = (p + d + 0.5) / vec2(uImageSize);
            float m = texture(uSkin, uv).r;
            float fw = texture(uFaceWeight, uv).r; // read in uniform control flow
            float cm = 0.0;
            if (uClothes > 0.0) cm = texture(uClothesMask, uv).r;
            if (m > 0.0) {
                ivec2 ms = textureSize(uFaceId, 0);
                ivec2 cell = clamp(ivec2(floor(uv * vec2(ms))), ivec2(0), ms - 1);
                int id = int(texelFetch(uFaceId, cell, 0).r * 255.0 + 0.5);
                float smoothAmt = uSmoothAll;
                float whitenAmt = uWhitenAll;
                float evenAmt = uEvenAll;
                if (id >= 1 && id <= $MAX_FACES) {
                    // Feathered per-face value: all + (face - all) * weight.
                    smoothAmt = uSmoothAll + (uSmoothFace[id - 1] - uSmoothAll) * fw;
                    whitenAmt = uWhitenAll + (uWhitenFace[id - 1] - uWhitenAll) * fw;
                    evenAmt = uEvenAll + (uEvenFace[id - 1] - uEvenAll) * fw;
                }
                if (smoothAmt != 0.0) c = smoothSkin(g, c, smoothAmt, m);
                if (evenAmt != 0.0) c = evenSkin(g, uv, c, evenAmt, m);
                if (whitenAmt != 0.0) c = whitenSkin(c, whitenAmt, m);
            }
            float tm = 0.0;
            float em = 0.0;
            if (uHasFeatures == 1) {
                tm = texture(uTeeth, uv).r;
                em = texture(uEyes, uv).r;
            }
            if (tm > 0.0 || em > 0.0) {
                ivec2 fs = textureSize(uFaceId, 0);
                ivec2 fcell = clamp(ivec2(floor(uv * vec2(fs))), ivec2(0), fs - 1);
                int fid = int(texelFetch(uFaceId, fcell, 0).r * 255.0 + 0.5);
                float teethAmt = uTeethAll;
                float eyesAmt = uEyesAll;
                if (fid >= 1 && fid <= $MAX_FACES) {
                    teethAmt = uTeethAll + (uTeethFace[fid - 1] - uTeethAll) * fw;
                    eyesAmt = uEyesAll + (uEyesFace[fid - 1] - uEyesAll) * fw;
                }
                if (tm > 0.0 && teethAmt != 0.0) c = teethFix(c, teethAmt, tm);
                if (em > 0.0 && eyesAmt != 0.0) c = eyeFix(c, eyesAmt, em);
            }
            if (cm > 0.0) {
                // Formula 7, after the skin steps: centre = post-skin colour, taps from the warped image.
                float k = CLOTHES_GAIN * uClothes * cm;
                vec3 cBase = bilateralMean(g, c, uClothesRadius, CLOTHES_SIGMA);
                vec3 cFine = bilateralMean(g, c, uClothesRadius * FINE, FINE_SIGMA);
                c += (cBase + (c - cFine) * TEXTURE_KEEP - c) * k;
            }
            fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
        }
    """.trimIndent() + "\n"

    /** Ops (pixels) packed for the ops texture: per op (c.x, c.y, r, kind) then (a or v.x, v.y, 0, 0). */
    fun packOps(ops: List<WarpOp>): FloatArray {
        require(ops.size <= MAX_OPS) { "quá $MAX_OPS phép bóp lưới: ${ops.size}" }
        val out = FloatArray(ops.size * 8)
        ops.forEachIndexed { i, op ->
            val o = i * 8
            out[o] = op.c.x
            out[o + 1] = op.c.y
            out[o + 2] = op.r
            out[o + 3] = if (op.gated) 2f else 0f
            when (op) {
                is WarpOp.Scale -> out[o + 4] = op.a
                is WarpOp.Move -> {
                    out[o + 3] += 1f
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

/**
 * Uniform values of a [BeautyPlan] for a [imageW] x [imageH] image (controller ruling R1). Pure Kotlin.
 * Every position is in pixels of THIS image (for a tiled export: the whole image, not the tile), so a tile reads
 * the same ops, leg remap and restore dots as the whole image would.
 */
class BeautyUniforms(plan: BeautyPlan, val imageW: Int, val imageH: Int) {
    /** 8 floats (2 texels) per op. */
    val ops: FloatArray = BeautyShaderSource.packOps(plan.pixelOps(imageW, imageH))
    val opCount: Int = ops.size / 8

    /** Leg remap (y0, ya, f, H) in pixels, as `BeautyMath` computes them (`legs.y0 * h`), or null. */
    val leg: FloatArray? = plan.legs?.let { floatArrayOf(it.y0 * imageH, it.ya * imageH, it.f, imageH.toFloat()) }
    val hasLeg: Boolean = leg != null

    /**
     * Restore dots in pixels, 4 floats per dot (c.x, c.y, r, 0). Dots only scale the ops' displacement, so without ops
     * none are sent (the leg shift is not touched by them).
     */
    val restores: FloatArray = if (opCount == 0) FloatArray(0) else plan.pixelRestores(imageW, imageH).let { dots ->
        require(dots.size <= BeautyShaderSource.MAX_RESTORES) { "quá ${BeautyShaderSource.MAX_RESTORES} chấm khôi phục: ${dots.size}" }
        FloatArray(dots.size * 4).also { out ->
            dots.forEachIndexed { i, d ->
                out[4 * i] = d.cx
                out[4 * i + 1] = d.cy
                out[4 * i + 2] = d.r
            }
        }
    }
    val restoreCount: Int = restores.size / 4

    /** Pass A has something to do: the ops and/or the leg remap. */
    val hasWarp: Boolean = opCount > 0 || hasLeg

    /** The plan has masks: they must be uploaded ([GlSkinMasks]) for the person factor of the warp, too. */
    val hasMasks: Boolean = plan.masks != null
    /** Trắng răng / sáng mắt có việc làm (cần mặt nạ răng, mắt). */
    val hasFeatures: Boolean = plan.hasFeatures
    val teethAll: Float = plan.teethAll
    val eyesAll: Float = plan.eyesAll
    val teethFace: FloatArray = BeautyShaderSource.faceValues(plan.teethFace, plan.teethAll)
    val eyesFace: FloatArray = BeautyShaderSource.faceValues(plan.eyesFace, plan.eyesAll)
    val hasSkin: Boolean = plan.masks != null && (
        plan.smoothAll != 0f || plan.whitenAll != 0f ||
            plan.smoothFace.any { it != 0f } || plan.whitenFace.any { it != 0f } || plan.hasEven
        ) || hasFeatures

    /** Clothes smoothing (formula 7) is active (needs the clothes plane of the masks). */
    val hasClothes: Boolean = plan.hasClothes
    val clothes: Float = if (hasClothes) plan.clothes else 0f
    val clothesRadius: Float = plan.clothesRadiusPx(imageW, imageH)
    val smoothAll: Float = plan.smoothAll
    val whitenAll: Float = plan.whitenAll
    val smoothFace: FloatArray = BeautyShaderSource.faceValues(plan.smoothFace, plan.smoothAll)
    val whitenFace: FloatArray = BeautyShaderSource.faceValues(plan.whitenFace, plan.whitenAll)
    val radius: Float = plan.radiusPx(imageW, imageH)

    /** Đều màu da: giá trị chung, theo mặt và bán kính lấy màu (điểm ảnh). */
    val hasEven: Boolean = plan.hasEven
    val evenAll: Float = plan.evenAll
    val evenFace: FloatArray = BeautyShaderSource.faceValues(plan.evenFace, plan.evenAll)
    val evenRadius: Float = plan.evenRadiusPx(imageW, imageH)

    /** Pass B (skin and/or clothes) has something to do. */
    val hasPassB: Boolean = hasMasks && (hasSkin || hasClothes)

    /**
     * Pixels the warped image must extend past sub-pass B's output on each side: B's bilinear taps reach
     * floor(p - rho) .. floor(p + rho) + 1, i.e. ceil(rho) + 1, rho the largest of the skin and (when active) clothes and
     * even-tone radius. Within `BeautyPlan.marginPx` by construction.
     */
    val warpPad: Int = ceil(max(radius, max(if (hasClothes) clothesRadius else 0f, if (hasEven) evenRadius else 0f))).toInt() + 1
}

/**
 * [SkinMasks] uploaded as R8 textures: skin, face weight, `warp` (uPerson: the person factor of the warp) and clothes (GL_LINEAR) and face id (GL_NEAREST).
 * GL thread only.
 */
class GlSkinMasks private constructor(
    val skinTexture: Int,
    val faceIdTexture: Int,
    val faceWeightTexture: Int,
    val personTexture: Int,
    val clothesTexture: Int,
    val teethTexture: Int,
    val eyesTexture: Int,
) {
    private var w = 0
    private var h = 0
    private var staging: ByteBuffer? = null

    fun fits(m: SkinMasks): Boolean = m.w == w && m.h == h

    /** Video: thay mặt nạ da, răng, mắt bằng của khung hình kế tiếp cùng cỡ ([fits]); các mặt nạ khác giữ nguyên. */
    fun update(m: SkinMasks) {
        require(fits(m)) { "mặt nạ da khác cỡ" }
        val buf = staging ?: ByteBuffer.allocateDirect(w * h).order(ByteOrder.nativeOrder()).also { staging = it }
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        for ((id, data) in listOf(skinTexture to m.skin, teethTexture to m.teeth, eyesTexture to m.eyes)) {
            buf.position(0)
            buf.put(data, 0, w * h)
            buf.position(0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)
            GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, w, h, GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, buf)
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    fun delete() {
        GLES30.glDeleteTextures(
            7, intArrayOf(skinTexture, faceIdTexture, faceWeightTexture, personTexture, clothesTexture, teethTexture, eyesTexture), 0,
        )
    }

    companion object {
        fun upload(m: SkinMasks): GlSkinMasks {
            val n = m.w * m.h
            require(
                m.w > 0 && m.h > 0 && m.skin.size == n && m.faceId.size == n && m.faceWeight.size == n &&
                    m.warp.size == n && m.clothes.size == n && m.teeth.size == n && m.eyes.size == n,
            ) { "mặt nạ da sai kích thước" }
            drainGlErrors() // drop stale errors so the check below is ours
            val ids = IntArray(7)
            GLES30.glGenTextures(7, ids, 0)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
            uploadR8(ids[0], m.w, m.h, m.skin, GLES30.GL_LINEAR)
            uploadR8(ids[1], m.w, m.h, m.faceId, GLES30.GL_NEAREST)
            uploadR8(ids[2], m.w, m.h, m.faceWeight, GLES30.GL_LINEAR)
            uploadR8(ids[3], m.w, m.h, m.warp, GLES30.GL_LINEAR)
            uploadR8(ids[4], m.w, m.h, m.clothes, GLES30.GL_LINEAR)
            uploadR8(ids[5], m.w, m.h, m.teeth, GLES30.GL_LINEAR)
            uploadR8(ids[6], m.w, m.h, m.eyes, GLES30.GL_LINEAR)
            val err = GLES30.glGetError()
            if (err != GLES30.GL_NO_ERROR) {
                GLES30.glDeleteTextures(7, ids, 0)
                throw IllegalStateException("Tải mặt nạ da ${m.w}x${m.h} lên GPU lỗi (GL 0x${Integer.toHexString(err)})")
            }
            return GlSkinMasks(ids[0], ids[1], ids[2], ids[3], ids[4], ids[5], ids[6]).also {
                it.w = m.w
                it.h = m.h
            }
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

/**
 * The warp ops (2 RGBA32F texels each) and the restore dots (1 texel each) of a [BeautyUniforms] as 1-row RGBA32F
 * textures, read with `texelFetch` (GL_NEAREST: no float filtering extension needed). A texture is 0 when its list is
 * empty, so a plan without ops/restores binds nothing extra. Upload failure (no RGBA32F texture support, out of
 * memory) throws an [IllegalStateException] with a Vietnamese message; callers treat it like any beauty-pass failure.
 * GL thread only.
 */
class GlWarpData private constructor(val opsTexture: Int, val restoreTexture: Int) {
    fun delete() {
        val ids = intArrayOf(opsTexture, restoreTexture).filter { it != 0 }.toIntArray()
        if (ids.isNotEmpty()) GLES30.glDeleteTextures(ids.size, ids, 0)
    }

    companion object {
        fun upload(u: BeautyUniforms): GlWarpData {
            drainGlErrors() // drop stale errors so the check below is ours
            var ops = 0
            var restore = 0
            try {
                if (u.opCount > 0) ops = uploadRgba32f(u.ops, u.opCount * 2)
                if (u.restoreCount > 0) restore = uploadRgba32f(u.restores, u.restoreCount)
                val err = GLES30.glGetError()
                check(err == GLES30.GL_NO_ERROR) {
                    "Tải ${u.opCount} phép bóp và ${u.restoreCount} chấm khôi phục lên GPU (texture RGBA32F) lỗi " +
                        "(GL 0x${Integer.toHexString(err)}); máy không hỗ trợ texture float?"
                }
            } catch (e: Throwable) {
                val ids = intArrayOf(ops, restore).filter { it != 0 }.toIntArray()
                if (ids.isNotEmpty()) GLES30.glDeleteTextures(ids.size, ids, 0)
                throw e
            }
            return GlWarpData(ops, restore)
        }

        /** [texels] RGBA32F texels in one row (the first 4 * texels floats of [data]). */
        private fun uploadRgba32f(data: FloatArray, texels: Int): Int {
            val buf = ByteBuffer.allocateDirect(texels * 16).order(ByteOrder.nativeOrder()).asFloatBuffer()
            buf.put(data, 0, texels * 4)
            buf.position(0)
            val id = IntArray(1)
            GLES30.glGenTextures(1, id, 0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id[0])
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA32F, texels, 1, 0, GLES30.GL_RGBA, GLES30.GL_FLOAT, buf)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
            return id[0]
        }
    }
}

/** The two compiled beauty programs. Create, use and [release] only on the thread that owns the GL context. */
class BeautyShader {
    private val warpProgram: Int = link("bóp lưới", BeautyShaderSource.WARP_FRAGMENT)
    private val skinProgram: Int = try {
        link("mịn/trắng da/là áo", BeautyShaderSource.SKIN_FRAGMENT)
    } catch (e: Exception) {
        GLES30.glDeleteProgram(warpProgram)
        throw e
    }

    /** Uniform locations of the inverse mapping, identical in both programs. */
    private class Mapping(program: Int) {
        val opsTex = GLES30.glGetUniformLocation(program, "uOpsTex")
        val restoreTex = GLES30.glGetUniformLocation(program, "uRestoreTex")
        val opCount = GLES30.glGetUniformLocation(program, "uOpCount")
        val restoreCount = GLES30.glGetUniformLocation(program, "uRestoreCount")
        val leg = GLES30.glGetUniformLocation(program, "uLeg")
        val hasLeg = GLES30.glGetUniformLocation(program, "uHasLeg")
        val person = GLES30.glGetUniformLocation(program, "uPerson")
        val hasPerson = GLES30.glGetUniformLocation(program, "uHasPerson")

        /** Sets the count/leg uniforms; the textures are bound by the caller on [opsUnit], [restoreUnit], [personUnit]. */
        fun set(u: BeautyUniforms, hasPersonMask: Boolean, opsUnit: Int, restoreUnit: Int, personUnit: Int) {
            GLES30.glUniform1i(opCount, u.opCount)
            GLES30.glUniform1i(restoreCount, u.restoreCount)
            GLES30.glUniform1i(hasLeg, if (u.hasLeg) 1 else 0)
            u.leg?.let { GLES30.glUniform4fv(leg, 1, it, 0) }
            GLES30.glUniform1i(hasPerson, if (hasPersonMask) 1 else 0)
            GLES30.glUniform1i(opsTex, opsUnit)
            GLES30.glUniform1i(restoreTex, restoreUnit)
            GLES30.glUniform1i(person, personUnit)
        }
    }

    private val wPosRect = GLES30.glGetUniformLocation(warpProgram, "uPosRect")
    private val wTexRect = GLES30.glGetUniformLocation(warpProgram, "uTexRect")
    private val wSrc = GLES30.glGetUniformLocation(warpProgram, "uSrc")
    private val wSrcOrigin = GLES30.glGetUniformLocation(warpProgram, "uSrcOrigin")
    private val wImageSize = GLES30.glGetUniformLocation(warpProgram, "uImageSize")
    private val wMap = Mapping(warpProgram)

    private val sPosRect = GLES30.glGetUniformLocation(skinProgram, "uPosRect")
    private val sTexRect = GLES30.glGetUniformLocation(skinProgram, "uTexRect")
    private val sWarp = GLES30.glGetUniformLocation(skinProgram, "uWarp")
    private val sWarpOrigin = GLES30.glGetUniformLocation(skinProgram, "uWarpOrigin")
    private val sImageSize = GLES30.glGetUniformLocation(skinProgram, "uImageSize")
    private val sMap = Mapping(skinProgram)
    private val sSkin = GLES30.glGetUniformLocation(skinProgram, "uSkin")
    private val sFaceId = GLES30.glGetUniformLocation(skinProgram, "uFaceId")
    private val sFaceWeight = GLES30.glGetUniformLocation(skinProgram, "uFaceWeight")
    private val sClothesMask = GLES30.glGetUniformLocation(skinProgram, "uClothesMask")
    private val sSmoothAll = GLES30.glGetUniformLocation(skinProgram, "uSmoothAll")
    private val sWhitenAll = GLES30.glGetUniformLocation(skinProgram, "uWhitenAll")
    private val sSmoothFace = GLES30.glGetUniformLocation(skinProgram, "uSmoothFace")
    private val sWhitenFace = GLES30.glGetUniformLocation(skinProgram, "uWhitenFace")
    private val sEvenAll = GLES30.glGetUniformLocation(skinProgram, "uEvenAll")
    private val sEvenFace = GLES30.glGetUniformLocation(skinProgram, "uEvenFace")
    private val sEvenRadius = GLES30.glGetUniformLocation(skinProgram, "uEvenRadius")
    private val sRadius = GLES30.glGetUniformLocation(skinProgram, "uRadius")
    private val sClothes = GLES30.glGetUniformLocation(skinProgram, "uClothes")
    private val sClothesRadius = GLES30.glGetUniformLocation(skinProgram, "uClothesRadius")
    private val sTeeth = GLES30.glGetUniformLocation(skinProgram, "uTeeth")
    private val sEyes = GLES30.glGetUniformLocation(skinProgram, "uEyes")
    private val sHasFeatures = GLES30.glGetUniformLocation(skinProgram, "uHasFeatures")
    private val sTeethAll = GLES30.glGetUniformLocation(skinProgram, "uTeethAll")
    private val sEyesAll = GLES30.glGetUniformLocation(skinProgram, "uEyesAll")
    private val sTeethFace = GLES30.glGetUniformLocation(skinProgram, "uTeethFace")
    private val sEyesFace = GLES30.glGetUniformLocation(skinProgram, "uEyesFace")

    private val quad: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply {
            put(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
            position(0)
        }

    /**
     * Sub-pass A into the bound framebuffer/viewport: the warped image. [srcTexture] texel (0,0) is full-image pixel
     * ([srcOriginX], [srcOriginY]). [posRect] = NDC of quad corners (0,0) and (1,1); [texRect] = same in full-image px.
     * [masks] (required when the plan has masks) gives the person factor; null = 1 everywhere. [data] holds the ops
     * and restore textures (required when the plan has ops).
     */
    fun drawWarp(
        srcTexture: Int,
        srcOriginX: Int,
        srcOriginY: Int,
        u: BeautyUniforms,
        masks: GlSkinMasks?,
        data: GlWarpData?,
        posRect: FloatArray,
        texRect: FloatArray,
    ) {
        require(u.opCount == 0 || data != null) { "thiếu texture phép bóp" }
        GLES30.glUseProgram(warpProgram)
        GLES30.glUniform4fv(wPosRect, 1, posRect, 0)
        GLES30.glUniform4fv(wTexRect, 1, texRect, 0)
        GLES30.glUniform2i(wSrcOrigin, srcOriginX, srcOriginY)
        GLES30.glUniform2i(wImageSize, u.imageW, u.imageH)
        // Units: 0 source, 1 person, 2 ops, 3 restore dots (the last three only when used).
        wMap.set(u, masks != null, opsUnit = 2, restoreUnit = 3, personUnit = 1)
        bind(1, if (masks != null) masks.personTexture else 0)
        if (u.opCount > 0) bind(2, data!!.opsTexture)
        if (u.restoreCount > 0) bind(3, data!!.restoreTexture)
        bind(0, srcTexture)
        GLES30.glUniform1i(wSrc, 0)
        drawQuad()
        for (unit in 3 downTo 1) bind(unit, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
    }

    /**
     * Sub-pass B into the bound framebuffer/viewport: smoothing + whitening and then clothes smoothing of
     * [warpTexture] (the warped image, or the source when there is no warp), whose texel (0,0) is full-image pixel
     * ([warpOriginX], [warpOriginY]). The masks are read at each pixel's source position (the mapping is recomputed
     * here, from [data] and the leg uniforms).
     */
    fun drawSkin(
        warpTexture: Int,
        warpOriginX: Int,
        warpOriginY: Int,
        u: BeautyUniforms,
        masks: GlSkinMasks,
        data: GlWarpData?,
        posRect: FloatArray,
        texRect: FloatArray,
    ) {
        require(u.opCount == 0 || data != null) { "thiếu texture phép bóp" }
        GLES30.glUseProgram(skinProgram)
        GLES30.glUniform4fv(sPosRect, 1, posRect, 0)
        GLES30.glUniform4fv(sTexRect, 1, texRect, 0)
        GLES30.glUniform2i(sWarpOrigin, warpOriginX, warpOriginY)
        GLES30.glUniform2i(sImageSize, u.imageW, u.imageH)
        // Units: 0 warp, 1 skin, 2 face id, 3 face weight, 4 person, 5 clothes, 6 ops, 7 restore dots, 8 teeth, 9 eyes.
        sMap.set(u, true, opsUnit = 6, restoreUnit = 7, personUnit = 4)
        GLES30.glUniform1f(sSmoothAll, u.smoothAll)
        GLES30.glUniform1f(sWhitenAll, u.whitenAll)
        GLES30.glUniform1fv(sSmoothFace, BeautyShaderSource.MAX_FACES, u.smoothFace, 0)
        GLES30.glUniform1fv(sWhitenFace, BeautyShaderSource.MAX_FACES, u.whitenFace, 0)
        GLES30.glUniform1f(sEvenAll, u.evenAll)
        GLES30.glUniform1fv(sEvenFace, BeautyShaderSource.MAX_FACES, u.evenFace, 0)
        GLES30.glUniform1f(sEvenRadius, u.evenRadius)
        GLES30.glUniform1f(sRadius, u.radius)
        GLES30.glUniform1f(sClothes, u.clothes)
        GLES30.glUniform1f(sClothesRadius, u.clothesRadius)
        GLES30.glUniform1i(sHasFeatures, if (u.hasFeatures) 1 else 0)
        GLES30.glUniform1f(sTeethAll, u.teethAll)
        GLES30.glUniform1f(sEyesAll, u.eyesAll)
        GLES30.glUniform1fv(sTeethFace, BeautyShaderSource.MAX_FACES, u.teethFace, 0)
        GLES30.glUniform1fv(sEyesFace, BeautyShaderSource.MAX_FACES, u.eyesFace, 0)
        GLES30.glUniform1i(sTeeth, 8)
        GLES30.glUniform1i(sEyes, 9)
        GLES30.glUniform1i(sWarp, 0)
        GLES30.glUniform1i(sSkin, 1)
        GLES30.glUniform1i(sFaceId, 2)
        GLES30.glUniform1i(sFaceWeight, 3)
        GLES30.glUniform1i(sClothesMask, 5)
        bind(1, masks.skinTexture)
        bind(2, masks.faceIdTexture)
        bind(3, masks.faceWeightTexture)
        bind(4, masks.personTexture)
        if (u.hasClothes) bind(5, masks.clothesTexture)
        if (u.opCount > 0) bind(6, data!!.opsTexture)
        if (u.restoreCount > 0) bind(7, data!!.restoreTexture)
        bind(8, if (u.hasFeatures) masks.teethTexture else 0)
        bind(9, if (u.hasFeatures) masks.eyesTexture else 0)
        bind(0, warpTexture)
        drawQuad()
        for (unit in 9 downTo 1) bind(unit, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
    }

    private fun bind(unit: Int, texture: Int) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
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
     * [masks] is required when the plan has masks ([BeautyUniforms.hasMasks]: skin values, the clothes plane and the
     * warp's person factor); [data] when it has ops. Sub-pass A (warp, ops and/or leg remap) runs only when the plan
     * warps; sub-pass B (skin, clothes) only when the plan smooths, reading A's output (or the source). Leaves the
     * output framebuffer bound.
     */
    fun run(
        u: BeautyUniforms,
        masks: GlSkinMasks?,
        data: GlWarpData?,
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
        if (u.hasWarp && masks != null && u.hasPassB) {
            // A: warped image over the output region grown by warpPad, then B reads it.
            val p = u.warpPad
            ensureWarp(w + 2 * p, h + 2 * p)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, warpFbo[0])
            GLES30.glViewport(0, 0, w + 2 * p, h + 2 * p)
            val warpRect = floatArrayOf((x - p).toFloat(), (y - p).toFloat(), (x + w + p).toFloat(), (y + h + p).toFloat())
            shader.drawWarp(srcTexture, srcOriginX, srcOriginY, u, masks, data, pos, warpRect)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, outFbo[0])
            GLES30.glViewport(0, 0, w, h)
            shader.drawSkin(warpTex[0], x - p, y - p, u, masks, data, pos, outRect)
        } else {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, outFbo[0])
            GLES30.glViewport(0, 0, w, h)
            if (masks != null && u.hasPassB) {
                shader.drawSkin(srcTexture, srcOriginX, srcOriginY, u, masks, data, pos, outRect) // no warp: B reads the source
            } else {
                shader.drawWarp(srcTexture, srcOriginX, srcOriginY, u, masks, data, pos, outRect) // warp only: A writes the output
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
