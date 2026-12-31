package com.tetherlut.app.render

import android.graphics.Bitmap
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.RestoreDot
import com.tetherlut.edit.beauty.BeautyMath
import com.tetherlut.edit.beauty.BeautyPlan
import com.tetherlut.edit.beauty.LegRemap
import com.tetherlut.edit.beauty.PersonMask
import com.tetherlut.edit.beauty.SkinMasks
import com.tetherlut.edit.beauty.Vec2
import com.tetherlut.edit.beauty.WarpOp
import com.tetherlut.edit.effects.EffectMath
import com.tetherlut.edit.effects.EffectSettings
import com.tetherlut.edit.effects.LocalKind
import com.tetherlut.edit.effects.LocalMask
import com.tetherlut.edit.effects.LocalStroke
import com.tetherlut.edit.effects.StrokeMode
import com.tetherlut.edit.lut.BuiltInLuts
import com.tetherlut.edit.lut.CubeLut
import com.tetherlut.edit.render.ColorMath
import kotlin.math.abs
import kotlin.random.Random
import kotlinx.coroutines.CancellationException

/**
 * Compares the GPU pipeline with the CPU reference on test images. Color: [ColorMath] on a 32x32 image, 4 parameter
 * sets plus one run with 16-pixel tiles to catch seams (tolerance 3). Beauty: [BeautyMath] then [ColorMath] on a
 * 64x64 image with a hand-made plan (1 Scale + 1 Move, skin mask on the left half, a feathered face-id square,
 * a person mask that fades out under the Move, smooth 80, whiten 60), once whole and once with 24-pixel tiles
 * (tolerance 6). A second beauty plan ("dáng": 2 Moves + 1 Scale read from the ops texture, leg remap, 3 restore dots,
 * clothes smoothing after skin smoothing) is checked the same way, whole and in 24-pixel tiles (tolerance 6), so the
 * ops/restore textures, the leg uniforms and the clothes pass are compared with `BeautyMath` too. Effects: a 96x64
 * image with every effect slider set and a synthetic person mask, once whole and once in 40-pixel tiles, against
 * `ColorMath` -> `EffectMath.downscale/buildLow/apply` (tolerance 6).
 * [Result.detail] is ready to log after
 * "GPU tự kiểm: ": "OK (sai số tối đa N)" or "LỆCH …" with the failing case, pixel and both colors.
 * [Result.maxDiff] is -1 when the GPU could not render at all.
 */
object GpuSelfCheck {
    data class Result(val ok: Boolean, val maxDiff: Int, val detail: String)

    private const val SIZE = 32
    private const val TOLERANCE = 3
    private const val SMALL_TILE = 16
    private const val BEAUTY_SIZE = 64
    private const val BEAUTY_TOLERANCE = 6
    private const val BEAUTY_TILE = 24
    private const val EFFECT_W = 96
    private const val EFFECT_H = 64
    private const val EFFECT_TILE = 40

    /** Wide strip: long edge 1800 > 1600 so the low image has k < 1 (manual bilinear) and the grain cell is > 1 px. */
    private const val EFFECT_WIDE_W = 1800
    private const val EFFECT_WIDE_H = 48

    private class Case(
        val name: String,
        val size: Int,
        val input: RenderInput,
        val maxTile: Int?,
        val tolerance: Int,
        val textured: Boolean = false,
        val height: Int = size,
        val effectImage: Boolean = false,
    )

    suspend fun run(r: OffscreenRenderer): Result {
        var maxDiff = 0
        val failures = ArrayList<String>()
        val images = HashMap<Int, Pair<IntArray, Bitmap>>()
        val effectImages = HashMap<Pair<Int, Int>, Pair<IntArray, Bitmap>>()
        try {
            for (case in cases()) {
                val n = case.size
                val h = case.height
                val (pixels, bitmap) = if (case.effectImage) {
                    effectImages.getOrPut(n to h) {
                        val px = effectImage(n, h)
                        px to Bitmap.createBitmap(px, n, h, Bitmap.Config.ARGB_8888)
                    }
                } else {
                    images.getOrPut(if (case.textured) -n else n) {
                        val px = if (case.textured) bodyImage(n) else testImage(n)
                        px to Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
                    }
                }
                val gpu = if (case.maxTile == null) r.render(bitmap, case.input) else r.renderTiled(bitmap, case.input, case.maxTile)
                if (gpu.width != n || gpu.height != h) {
                    failures += "${case.name}: ảnh ra ${gpu.width}x${gpu.height}, cần ${n}x$h"
                    gpu.recycle()
                    continue
                }
                val got = IntArray(n * h)
                gpu.getPixels(got, 0, n, 0, 0, n, h)
                gpu.recycle()
                val beautified = case.input.beauty?.let { BeautyMath.render(pixels, n, h, it) } ?: pixels
                val want = withEffects(
                    ColorMath.render(beautified, n, h, case.input.params, case.input.lut), n, h, case.input,
                )

                var worst = 0
                var worstAt = 0
                for (i in got.indices) {
                    val d = channelDiff(got[i], want[i])
                    if (d > worst) {
                        worst = d
                        worstAt = i
                    }
                }
                maxDiff = maxOf(maxDiff, worst)
                if (worst > case.tolerance) {
                    failures += "${case.name}: sai số $worst > ${case.tolerance} tại (${worstAt % n},${worstAt / n}) " +
                        "GPU ${hex(got[worstAt])} CPU ${hex(want[worstAt])}"
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return Result(false, -1, "LỆCH – GPU không dựng được ảnh: ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            images.values.forEach { it.second.recycle() }
            effectImages.values.forEach { it.second.recycle() }
        }
        return if (failures.isEmpty()) {
            Result(true, maxDiff, "OK (sai số tối đa $maxDiff)")
        } else {
            Result(
                false, maxDiff,
                "LỆCH (sai số tối đa $maxDiff, GL_MAX_TEXTURE_SIZE ${r.maxTextureSize}) – " + failures.joinToString("; "),
            )
        }
    }

    private fun cases(): List<Case> {
        val warm = BuiltInLuts.all.first { it.first == "Ấm áp" }.second
        val exposure = params(Adjust.EXPOSURE to 30f, Adjust.CONTRAST to 25f, Adjust.SATURATION to 40f)
        val balance = params(
            Adjust.TEMPERATURE to 40f, Adjust.TINT to -30f, Adjust.SHADOWS to 50f,
            Adjust.HIGHLIGHTS to -40f, Adjust.VIBRANCE to 60f,
        )
        val detail = EditParams(
            "Ấm áp",
            mapOf(Adjust.SHARPNESS to 60f, Adjust.NOISE_REDUCTION to 40f, Adjust.LUT_STRENGTH to 70f),
        )
        fun color(name: String, p: EditParams, lut: CubeLut?, tile: Int?) =
            Case(name, SIZE, RenderInput(p, lut, null), tile, TOLERANCE)
        // Sharpening reads the 3x3 neighborhood of the beauty output, so the tiled case also tests that seam.
        val beauty = RenderInput(params(Adjust.SHARPNESS to 40f, Adjust.EXPOSURE to 10f), null, beautyPlan())
        val even = RenderInput(params(Adjust.SHARPNESS to 40f), null, evenPlan())
        val body = RenderInput(params(Adjust.SHARPNESS to 40f, Adjust.EXPOSURE to 10f), null, bodyPlan())
        val effects = effectInput()
        return listOf(
            color("mặc định", EditParams.DEFAULT, null, null),
            color("phơi sáng+tương phản+bão hòa", exposure, null, null),
            color("nhiệt độ+tông+tối/sáng+độ rực", balance, null, null),
            color("nét+giảm nhiễu+LUT Ấm áp 70", detail, warm, null),
            color("nét+giảm nhiễu+LUT Ấm áp 70, khối $SMALL_TILE", detail, warm, SMALL_TILE),
            Case("làm đẹp (phóng+dời, mịn 80, trắng 60)", BEAUTY_SIZE, beauty, null, BEAUTY_TOLERANCE),
            Case("làm đẹp, khối $BEAUTY_TILE", BEAUTY_SIZE, beauty, BEAUTY_TILE, BEAUTY_TOLERANCE),
            Case("đều màu da", BEAUTY_SIZE, even, null, BEAUTY_TOLERANCE, true),
            Case("đều màu da, khối $BEAUTY_TILE", BEAUTY_SIZE, even, BEAUTY_TILE, BEAUTY_TOLERANCE, true),
            Case("dáng (thân+kéo chân+khôi phục+là áo)", BEAUTY_SIZE, body, null, BEAUTY_TOLERANCE, true),
            Case("dáng, khối $BEAUTY_TILE", BEAUTY_SIZE, body, BEAUTY_TILE, BEAUTY_TOLERANCE, true),
            Case("hiệu ứng", EFFECT_W, effects, null, BEAUTY_TOLERANCE, height = EFFECT_H, effectImage = true),
            Case("chỉnh theo vùng", EFFECT_W, locals(), null, TOLERANCE, height = EFFECT_H, effectImage = true),
            Case("chỉnh theo vùng, khối $EFFECT_TILE", EFFECT_W, locals(), EFFECT_TILE, TOLERANCE, height = EFFECT_H, effectImage = true),
            Case(
                "hiệu ứng nhiều khối $EFFECT_TILE", EFFECT_W, effects, EFFECT_TILE, BEAUTY_TOLERANCE,
                height = EFFECT_H, effectImage = true,
            ),
            Case(
                "hiệu ứng, ảnh dài ${EFFECT_WIDE_W}x$EFFECT_WIDE_H (k<1, hạt > 1 px)", EFFECT_WIDE_W, effects, null,
                BEAUTY_TOLERANCE, height = EFFECT_WIDE_H, effectImage = true,
            ),
        )
    }

    /** CPU expectation of the effects stage on the color result [colored] (w x h): the same steps as the renderer. */
    private fun withEffects(colored: IntArray, w: Int, h: Int, input: RenderInput): IntArray {
        var s = EffectSettings.from(input.params)
        if (input.person == null && s.bgBlur != 0f) s = s.copy(bgBlur = 0f)
        if (s.isIdentity) return colored
        var low: com.tetherlut.edit.effects.EffectLow? = null
        if (s.needsLow) {
            val img = EffectMath.downscale(w, h) { y, out -> System.arraycopy(colored, y * w, out, 0, w) }
            val person = input.person?.let { EffectMath.personLow(it, img.w, img.h, input.activeBeauty) }
            low = EffectMath.buildLow(img, s, person)
        }
        return EffectMath.apply(colored, w, h, 0, 0, w, h, s, low)
    }

    /** Every effect slider set (background blur above 50, so both blur levels are used), plus a little exposure. */
    private fun effectInput() = RenderInput(
        params(
            Adjust.EXPOSURE to 10f, Adjust.GRAIN to 50f, Adjust.VIGNETTE to 60f, Adjust.LIGHT_LEAK to 50f,
            Adjust.BG_BLUR to 80f, Adjust.BLOOM to 60f, Adjust.HALATION to 60f, Adjust.BW to 40f,
            Adjust.BW_TONE to 50f, Adjust.SPLIT_AMOUNT to 60f, Adjust.SPLIT_SHADOW_HUE to 220f,
            Adjust.SPLIT_HIGHLIGHT_HUE to 40f,
        ),
        null, null, effectPerson(),
    )

    /** Bốn vùng khác hình, trong đó có vùng tự vẽ, dùng đủ các thanh màu. */
    private fun locals() = RenderInput(
        EditParams.DEFAULT.copy(
            locals = listOf(
                LocalMask(LocalKind.RECT, 0.4f, 0.5f, 0.25f, 0.2f, exposure = 40f, warmth = 30f, angle = 30f),
                LocalMask(
                    LocalKind.DRAWN, 0f, 0f, 0f, 0f, color = 70f, colorHue = 210f,
                    strokes = listOfNotNull(LocalStroke.of(StrokeMode.PAINT, 0.08f, floatArrayOf(0.2f, 0.3f, 0.8f, 0.6f))),
                ),
                LocalMask(LocalKind.BAND, 0.5f, 0.5f, 0.6f, 0.7f, tint = -50f, hue = 60f, contrast = 30f),
                LocalMask(LocalKind.DIAMOND, 0.7f, 0.4f, 0.2f, 0.3f, invert = true, saturation = -40f),
            ),
        ),
        null, null,
    )

    /** 48x32 person mask: a soft ellipse (255 inside, a ramp to 0 at its rim) left of the centre. */
    internal fun effectPerson(): PersonMask {
        val mw = EFFECT_W / 2
        val mh = EFFECT_H / 2
        val v = ByteArray(mw * mh) {
            val dx = ((it % mw) + 0.5f - 0.4f * mw) / (0.22f * mw)
            val dy = ((it / mw) + 0.5f - 0.5f * mh) / (0.42f * mh)
            val d = kotlin.math.sqrt(dx * dx + dy * dy)
            (255f * (1.5f - d).coerceIn(0f, 1f)).toInt().toByte()
        }
        return PersonMask(mw, mh, v)
    }

    /**
     * Test image for the effects: a mid-grey/colour gradient with seeded noise, a bright block (x 64..84, y 8..28,
     * near white, so bloom and halation have a source) and a dark band at the bottom.
     */
    internal fun effectImage(w: Int, h: Int): IntArray {
        val rnd = Random(5150)
        return IntArray(w * h) {
            val x = it % w
            val y = it / w
            val n = rnd.nextInt(-10, 11)
            val (r, g, b) = when {
                x in 64..84 && y in 8..28 -> Triple(252 + n / 5, 250 + n / 5, 240 + n / 5)
                y >= h - 12 -> Triple(30 + n, 40 + n, 55 + n)
                else -> Triple(60 + x * 120 / w + n, 90 + y * 90 / h + n, 160 - x * 80 / w + n)
            }
            (255 shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
        }
    }

    /**
     * Hand-made "body" plan for the 64x64 image: three non-overlapping ops (Move +1.5 px at (18,30) R 9, Move -1.5 px
     * at (46,28) R 9, Scale 0.12 at (32,44) R 8), a leg remap (y0 0.6, ya 0.85, f 1.08: largest shift 1.28 px), three
     * restore dots (two cancel part of the Moves, one the Scale), skin smoothing/whitening on the left half (rho 1 px)
     * and clothes smoothing 0.8 (rho_c 1.5 px) over cells x 6..26 / y 14..30, so the clothes region crosses the skin
     * edge (the clothes centre colour must be the post-skin one). Person: 255 on cells 4..27 with a 128 ramp.
     * `marginPx` is 8 (+1 for the colour pass), so 24-pixel tiles keep a 6-pixel step. Masks are 32x32.
     */
    internal fun bodyPlan(): BeautyPlan {
        val s = BEAUTY_SIZE.toFloat()
        val ops = listOf(
            WarpOp.Move(Vec2(18f / s, 30f / s), 9f / s, Vec2(1.5f / s, 0f)),
            WarpOp.Move(Vec2(46f / s, 28f / s), 9f / s, Vec2(-1.5f / s, 0f)),
            WarpOp.Scale(Vec2(32f / s, 44f / s), 8f / s, 0.12f),
        )
        val mw = BEAUTY_SIZE / 2
        val skin = ByteArray(mw * mw) { if (it % mw < mw / 2) 255.toByte() else 0 }
        val faceId = ByteArray(mw * mw) { if (it % mw in 4..11 && it / mw in 4..11) 1 else 0 }
        val ramp = intArrayOf(40, 128, 255, 255, 255, 255, 128, 40)
        val faceWeight = ByteArray(mw * mw) {
            val x = it % mw
            val y = it / mw
            if (x in 4..11 && y in 4..11) minOf(ramp[x - 4], ramp[y - 4]).toByte() else 0
        }
        val person = ByteArray(mw * mw) {
            val x = it % mw
            when (x) {
                in 4..27 -> 255
                3, 28 -> 128
                else -> 0
            }.toByte()
        }
        val clothes = ByteArray(mw * mw) {
            val x = it % mw
            val y = it / mw
            when {
                y !in 14..30 || x !in 6..26 -> 0
                x == 6 || x == 26 -> 128
                else -> 255
            }.toByte()
        }
        return BeautyPlan(
            ops, SkinMasks(mw, mw, skin, faceId, faceWeight, person, clothes),
            smoothAll = 50f, whitenAll = 30f,
            smoothFace = floatArrayOf(80f), whitenFace = floatArrayOf(10f),
            radiusNorm = 1f / s,
            legs = LegRemap(0.6f, 0.85f, 1.08f),
            restores = listOf(
                RestoreDot(20f / s, 30f / s, 5f / s),
                RestoreDot(46f / s, 27f / s, 3.5f / s),
                RestoreDot(36f / s, 44f / s, 3f / s),
            ),
            clothes = 0.8f, clothesRadiusNorm = 1.5f / s,
        )
    }

    private fun params(vararg v: Pair<Adjust, Float>) = EditParams(null, mapOf(*v))

    /**
     * Hand-made plan for a 64x64 image (coordinates normalized as in ruling R1). The two ops' discs do not overlap,
     * so the warp reach is the Move's 2.3 px; with rho 1.5 px `marginPx` is 8 and 24-pixel tiles still have 6-pixel
     * steps. Masks 32x32 (2 image px per cell):
     * - skin: left half; the Move straddles its edge (x = 32), so reading the masks at the source position matters;
     * - face id 1 on cells 4..11 (image pixels 8..23, under the Scale) with a feathered weight (40, 128, 255 inward),
     *   blending the face values with the "Tất cả" values;
     * - person: a band of 100 on cell rows 12..13 through the Scale's centre and a fade to 0 from cell column 20
     *   (under the Move's right part), so the warp is scaled by the person factor.
     */
    internal fun beautyPlan(): BeautyPlan {
        val s = BEAUTY_SIZE.toFloat()
        val ops = listOf(
            WarpOp.Scale(Vec2(20.3f / s, 24.7f / s), 9.5f / s, 0.15f),
            WarpOp.Move(Vec2(34.2f / s, 40.6f / s), 11f / s, Vec2(2.0f / s, -1.2f / s)),
        )
        val mw = BEAUTY_SIZE / 2
        val skin = ByteArray(mw * mw) { if (it % mw < mw / 2) 255.toByte() else 0 }
        val faceId = ByteArray(mw * mw) { if (it % mw in 4..11 && it / mw in 4..11) 1 else 0 }
        val ramp = intArrayOf(40, 128, 255, 255, 255, 255, 128, 40)
        val faceWeight = ByteArray(mw * mw) {
            val x = it % mw
            val y = it / mw
            if (x in 4..11 && y in 4..11) minOf(ramp[x - 4], ramp[y - 4]).toByte() else 0
        }
        val person = ByteArray(mw * mw) {
            val x = it % mw
            when {
                x >= 22 -> 0
                x == 21 -> 85
                x == 20 -> 170
                it / mw in 12..13 -> 100
                else -> 255
            }.toByte()
        }
        return BeautyPlan(
            ops, SkinMasks(mw, mw, skin, faceId, faceWeight, person),
            smoothAll = 80f, whitenAll = 60f,
            smoothFace = floatArrayOf(40f), whitenFace = floatArrayOf(20f),
            radiusNorm = 1.5f / s,
        )
    }

    /** [beautyPlan]'s warp and masks with only the even-tone step: colour radius 3 px, so `marginPx` is 9 (24-pixel tiles). */
    internal fun evenPlan(): BeautyPlan {
        val b = beautyPlan()
        return BeautyPlan(
            b.ops, b.masks, 0f, 0f, FloatArray(0), FloatArray(0), radiusNorm = 3f / BeautyMath.EVEN_RADIUS / BEAUTY_SIZE,
            evenAll = 90f, evenFace = floatArrayOf(40f),
        )
    }

    /**
     * [testImage] with a low-contrast textured patch (mid grey 120 plus seeded noise of +-20, about 0.08) under the
     * clothes mask (pixels x 10..54, y 26..62), so clothes smoothing visibly changes the output.
     */
    internal fun bodyImage(size: Int): IntArray {
        val px = testImage(size)
        val rnd = Random(77)
        for (y in 26..62) for (x in 10..54) {
            val n = rnd.nextInt(-20, 21)
            px[y * size + x] = (255 shl 24) or ((120 + n) shl 16) or ((124 + rnd.nextInt(-20, 21)) shl 8) or (130 + rnd.nextInt(-20, 21))
        }
        return px
    }

    /** Top: color gradient. Bottom-left: 4x4 black/white checker (hard edges). Bottom-right: seeded noise. */
    internal fun testImage(size: Int): IntArray {
        val rnd = Random(20261210)
        val step = 256 / size
        val px = IntArray(size * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val (r, g, b) = when {
                    y < size / 2 -> Triple(x * step, y * 2 * step, 255 - x * step)
                    x < size / 2 -> if (((x / 4) + (y / 4)) % 2 == 0) Triple(0, 0, 0) else Triple(255, 255, 255)
                    else -> Triple(rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256))
                }
                px[y * size + x] = (255 shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return px
    }

    private fun channelDiff(a: Int, b: Int): Int = maxOf(
        abs(((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)),
        abs(((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)),
        abs((a and 0xFF) - (b and 0xFF)),
    )

    private fun hex(c: Int): String = "#%06X".format(c and 0xFFFFFF)
}
