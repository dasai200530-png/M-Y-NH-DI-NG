package com.tetherlut.app.render

import android.graphics.Bitmap
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.beauty.BeautyMath
import com.tetherlut.edit.beauty.BeautyPlan
import com.tetherlut.edit.beauty.SkinMasks
import com.tetherlut.edit.beauty.Vec2
import com.tetherlut.edit.beauty.WarpOp
import com.tetherlut.edit.lut.BuiltInLuts
import com.tetherlut.edit.lut.CubeLut
import com.tetherlut.edit.render.ColorMath
import kotlinx.coroutines.CancellationException
import kotlin.math.abs
import kotlin.random.Random

/**
 * Compares the GPU pipeline with the CPU reference on test images. Color: [ColorMath] on a 32x32 image, 4 parameter
 * sets plus one run with 16-pixel tiles to catch seams (tolerance 3). Beauty: [BeautyMath] then [ColorMath] on a
 * 64x64 image with a hand-made plan (1 Scale + 1 Move, skin mask on the left half, a feathered face-id square,
 * a person mask that fades out under the Move, smooth 80, whiten 60), once whole and once with 24-pixel tiles
 * (tolerance 6). [Result.detail] is ready to log after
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

    private class Case(
        val name: String,
        val size: Int,
        val input: RenderInput,
        val maxTile: Int?,
        val tolerance: Int,
    )

    suspend fun run(r: OffscreenRenderer): Result {
        var maxDiff = 0
        val failures = ArrayList<String>()
        val images = HashMap<Int, Pair<IntArray, Bitmap>>()
        try {
            for (case in cases()) {
                val n = case.size
                val (pixels, bitmap) = images.getOrPut(n) {
                    val px = testImage(n)
                    px to Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
                }
                val gpu = if (case.maxTile == null) r.render(bitmap, case.input) else r.renderTiled(bitmap, case.input, case.maxTile)
                if (gpu.width != n || gpu.height != n) {
                    failures += "${case.name}: ảnh ra ${gpu.width}x${gpu.height}, cần ${n}x$n"
                    gpu.recycle()
                    continue
                }
                val got = IntArray(n * n)
                gpu.getPixels(got, 0, n, 0, 0, n, n)
                gpu.recycle()
                val beautified = case.input.beauty?.let { BeautyMath.render(pixels, n, n, it) } ?: pixels
                val want = ColorMath.render(beautified, n, n, case.input.params, case.input.lut)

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
        return listOf(
            color("mặc định", EditParams.DEFAULT, null, null),
            color("phơi sáng+tương phản+bão hòa", exposure, null, null),
            color("nhiệt độ+tông+tối/sáng+độ rực", balance, null, null),
            color("nét+giảm nhiễu+LUT Ấm áp 70", detail, warm, null),
            color("nét+giảm nhiễu+LUT Ấm áp 70, khối $SMALL_TILE", detail, warm, SMALL_TILE),
            Case("làm đẹp (phóng+dời, mịn 80, trắng 60)", BEAUTY_SIZE, beauty, null, BEAUTY_TOLERANCE),
            Case("làm đẹp, khối $BEAUTY_TILE", BEAUTY_SIZE, beauty, BEAUTY_TILE, BEAUTY_TOLERANCE),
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
    private fun beautyPlan(): BeautyPlan {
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

    /** Top: color gradient. Bottom-left: 4x4 black/white checker (hard edges). Bottom-right: seeded noise. */
    private fun testImage(size: Int): IntArray {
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
