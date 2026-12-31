package com.tetherlut.app.render

import android.graphics.Bitmap
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.lut.BuiltInLuts
import com.tetherlut.edit.lut.CubeLut
import com.tetherlut.edit.render.ColorMath
import kotlinx.coroutines.CancellationException
import kotlin.math.abs
import kotlin.random.Random

/**
 * Compares the GPU pipeline with the CPU reference [ColorMath] on a 32x32 test image: 4 parameter sets, plus one
 * run with 16-pixel tiles to catch seams. [Result.detail] is ready to log after "GPU tự kiểm: ":
 * "OK (sai số tối đa N)" or "LỆCH …" with the failing case, pixel and both colors. [Result.maxDiff] is -1 when
 * the GPU could not render at all.
 */
object GpuSelfCheck {
    data class Result(val ok: Boolean, val maxDiff: Int, val detail: String)

    private const val SIZE = 32
    private const val TOLERANCE = 3
    private const val SMALL_TILE = 16

    private class Case(val name: String, val params: EditParams, val lut: CubeLut?, val maxTile: Int?)

    suspend fun run(r: OffscreenRenderer): Result {
        val pixels = testImage()
        val bitmap = Bitmap.createBitmap(pixels, SIZE, SIZE, Bitmap.Config.ARGB_8888)
        var maxDiff = 0
        val failures = ArrayList<String>()
        try {
            for (case in cases()) {
                val gpu = if (case.maxTile == null) {
                    r.render(bitmap, case.params, case.lut)
                } else {
                    r.renderTiled(bitmap, case.params, case.lut, case.maxTile)
                }
                if (gpu.width != SIZE || gpu.height != SIZE) {
                    failures += "${case.name}: ảnh ra ${gpu.width}x${gpu.height}, cần ${SIZE}x$SIZE"
                    gpu.recycle()
                    continue
                }
                val got = IntArray(SIZE * SIZE)
                gpu.getPixels(got, 0, SIZE, 0, 0, SIZE, SIZE)
                gpu.recycle()
                val want = ColorMath.render(pixels, SIZE, SIZE, case.params, case.lut)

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
                if (worst > TOLERANCE) {
                    failures += "${case.name}: sai số $worst tại (${worstAt % SIZE},${worstAt / SIZE}) " +
                        "GPU ${hex(got[worstAt])} CPU ${hex(want[worstAt])}"
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return Result(false, -1, "LỆCH – GPU không dựng được ảnh: ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            bitmap.recycle()
        }
        return if (failures.isEmpty()) {
            Result(true, maxDiff, "OK (sai số tối đa $maxDiff)")
        } else {
            Result(
                false, maxDiff,
                "LỆCH (sai số tối đa $maxDiff > $TOLERANCE, GL_MAX_TEXTURE_SIZE ${r.maxTextureSize}) – " +
                    failures.joinToString("; "),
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
        return listOf(
            Case("mặc định", EditParams.DEFAULT, null, null),
            Case("phơi sáng+tương phản+bão hòa", exposure, null, null),
            Case("nhiệt độ+tông+tối/sáng+độ rực", balance, null, null),
            Case("nét+giảm nhiễu+LUT Ấm áp 70", detail, warm, null),
            Case("nét+giảm nhiễu+LUT Ấm áp 70, khối $SMALL_TILE", detail, warm, SMALL_TILE),
        )
    }

    private fun params(vararg v: Pair<Adjust, Float>) = EditParams(null, mapOf(*v))

    /** Top: color gradient. Bottom-left: 4x4 black/white checker (hard edges). Bottom-right: seeded noise. */
    private fun testImage(): IntArray {
        val rnd = Random(20261210)
        val px = IntArray(SIZE * SIZE)
        for (y in 0 until SIZE) {
            for (x in 0 until SIZE) {
                val (r, g, b) = when {
                    y < SIZE / 2 -> Triple(x * 8, y * 16, 255 - x * 8)
                    x < SIZE / 2 -> if (((x / 4) + (y / 4)) % 2 == 0) Triple(0, 0, 0) else Triple(255, 255, 255)
                    else -> Triple(rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256))
                }
                px[y * SIZE + x] = (255 shl 24) or (r shl 16) or (g shl 8) or b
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
