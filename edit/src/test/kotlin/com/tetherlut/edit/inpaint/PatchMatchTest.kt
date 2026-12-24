package com.tetherlut.edit.inpaint

import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PatchMatchTest {
    private fun gray(v: Int) = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
    private fun lum(p: Int) = ((p shr 16 and 255) + (p shr 8 and 255) + (p and 255)) / 3.0

    private fun inp(
        src: IntArray,
        w: Int,
        h: Int,
        mask: ByteArray,
        seed: Long = 1,
        isCancelled: () -> Boolean = { false },
        progress: (Float) -> Unit = {},
    ): IntArray = PatchMatch.inpaint(src, w, h, mask, seed, isCancelled, progress)!!

    @Test
    fun noValidSourceReturnsNullWithoutHanging() {
        val w = 40
        val h = 40
        val src = IntArray(w * h) { gray(90) }
        // Chỉ chừa vài điểm rải rác: không cửa sổ 7x7 nào trống.
        val mask = maskRect(w, h, 0, 0, w, h)
        mask[0] = 0
        mask[w * h - 1] = 0
        assertNull(PatchMatch.inpaint(src, w, h, mask))
        assertNull(PatchMatch.inpaint(IntArray(25), 5, 5, maskRect(5, 5, 1, 1, 2, 2)))
    }

    @Test
    fun emptyMaskReturnsCopy() {
        val src = IntArray(16 * 16) { gray(it % 200) }
        assertContentEquals(src, PatchMatch.inpaint(src, 16, 16, ByteArray(256)))
    }

    @Test
    fun largeWorkArea2048WithBigHole() {
        val w = 2048
        val h = 2048
        val src = IntArray(w * h) { gray(stripe(it % w)) }
        val mask = maskRect(w, h, 874, 874, 1174, 1174)
        val rt = Runtime.getRuntime()
        System.gc()
        val before = rt.totalMemory() - rt.freeMemory()
        val t0 = System.nanoTime()
        val out = inp(src, w, h, mask)
        val ms = (System.nanoTime() - t0) / 1_000_000
        val after = rt.totalMemory() - rt.freeMemory()
        println("PATCHMATCH_2048_300 ms=$ms heapDeltaMB=${(after - before) / 1_048_576} totalMB=${rt.totalMemory() / 1_048_576}")
        assertEquals(w * h, out.size)
        assertTrue(ms < 120_000, "took $ms ms")
    }

    private fun stripe(x: Int) = (128 + 100 * sin(2 * Math.PI * x / 10.0)).toInt()

    private fun maskRect(w: Int, h: Int, x0: Int, y0: Int, x1: Int, y1: Int): ByteArray {
        val m = ByteArray(w * h)
        for (y in y0 until y1) for (x in x0 until x1) m[y * w + x] = 255.toByte()
        return m
    }

    @Test
    fun stripesAreContinuedWithMatchingMeanAndColumnCorrelation() {
        val w = 96
        val h = 96
        val src = IntArray(w * h) { gray(stripe(it % w)) }
        val mask = maskRect(w, h, 36, 36, 60, 60)
        val out = inp(src, w, h, mask)
        val holeMean = (36 until 60).flatMap { y -> (36 until 60).map { x -> lum(out[y * w + x]) } }.average()
        val refMean = (36 until 60).map { stripe(it).toDouble() }.average()
        assertTrue(abs(holeMean - refMean) <= 0.05 * 255, "mean $holeMean vs $refMean")
        val a = (36 until 60).map { x -> (36 until 60).map { y -> lum(out[y * w + x]) }.average() }
        val b = (36 until 60).map { stripe(it).toDouble() }
        assertTrue(corr(a, b) >= 0.8, "corr ${corr(a, b)}")
    }

    private fun corr(a: List<Double>, b: List<Double>): Double {
        val ma = a.average()
        val mb = b.average()
        var sab = 0.0
        var saa = 0.0
        var sbb = 0.0
        for (i in a.indices) {
            sab += (a[i] - ma) * (b[i] - mb)
            saa += (a[i] - ma) * (a[i] - ma)
            sbb += (b[i] - mb) * (b[i] - mb)
        }
        return sab / sqrt(saa * sbb)
    }

    /** Vân ngẫu nhiên (cỏ, vữa, vải): vùng vá phải còn vân như xung quanh, không phải một mảng mờ. */
    @Test
    fun filledTextureKeepsItsGrain() {
        val w = 160
        val h = 160
        val rnd = java.util.Random(7)
        val n = FloatArray(w * h) { rnd.nextFloat() - 0.5f }
        val src = IntArray(w * h) { i ->
            val x = (i % w).coerceIn(1, w - 2)
            val y = (i / w).coerceIn(1, h - 2)
            var s = 0f
            for (dy in -1..1) for (dx in -1..1) s += n[(y + dy) * w + x + dx] * (if (dx == 0) 2 else 1) * (if (dy == 0) 2 else 1) / 16f
            gray((120 + 150 * s).toInt().coerceIn(0, 255))
        }
        val out = inp(src, w, h, maskRect(w, h, 55, 55, 105, 105))
        fun grain(x0: Int, x1: Int): Double {
            var s = 0.0
            var c = 0
            for (y in 58 until 102) for (x in x0 until x1) {
                val i = y * w + x
                val v = 4 * lum(out[i]) - lum(out[i - 1]) - lum(out[i + 1]) - lum(out[i - w]) - lum(out[i + w])
                s += v * v
                c++
            }
            return sqrt(s / c)
        }
        val ratio = grain(58, 102) / grain(4, 48)
        assertTrue(ratio in 0.93..1.1, "vân trong vùng vá bằng $ratio lần xung quanh")
    }

    @Test
    fun flatBackgroundStaysFlatAndKnownPixelsUntouched() {
        val w = 80
        val h = 64
        val src = IntArray(w * h) { gray(120) }
        val mask = maskRect(w, h, 20, 20, 50, 44)
        val out = inp(src, w, h, mask)
        for (i in out.indices) {
            val v = out[i] and 255
            if (mask[i].toInt() == 0) assertEquals(src[i], out[i]) else assertTrue(abs(v - 120) <= 2, "px $i = $v")
        }
    }

    @Test
    fun holesTouchingEdgesWork() {
        val w = 64
        val h = 64
        val src = IntArray(w * h) { gray(stripe(it % w)) }
        for (m in listOf(maskRect(w, h, 0, 0, 20, 20), maskRect(w, h, 0, 20, 12, 44), maskRect(w, h, 50, 50, 64, 64))) {
            val out = inp(src, w, h, m)
            assertEquals(w * h, out.size)
            for (i in out.indices) if (m[i].toInt() == 0) assertEquals(src[i], out[i])
        }
    }

    @Test
    fun sameSeedSameResult() {
        val w = 64
        val h = 64
        val src = IntArray(w * h) { gray((it * 7919) % 251) }
        val mask = maskRect(w, h, 24, 24, 40, 40)
        assertContentEquals(inp(src, w, h, mask, seed = 5), inp(src, w, h, mask, seed = 5))
    }

    @Test
    fun cancelThrowsCancellationException() {
        val w = 64
        val h = 64
        val src = IntArray(w * h) { gray(stripe(it % w)) }
        var calls = 0
        assertFailsWith<CancellationException> {
            inp(src, w, h, maskRect(w, h, 20, 20, 40, 40), isCancelled = { ++calls > 50 })
        }
    }

    @Test
    fun progressIsMonotonicAndReachesOne() {
        val w = 64
        val h = 64
        val src = IntArray(w * h) { gray(stripe(it % w)) }
        val seen = mutableListOf<Float>()
        inp(src, w, h, maskRect(w, h, 20, 20, 40, 40), progress = { seen += it })
        assertTrue(seen.isNotEmpty() && seen.last() == 1f)
        for (i in 1 until seen.size) assertTrue(seen[i] >= seen[i - 1])
        assertTrue(seen.all { it in 0f..1f })
    }

    @Test
    fun workAreaOf512WithHundredHoleIsFast() {
        val w = 512
        val h = 512
        val src = IntArray(w * h) { gray(stripe(it % w)) }
        val mask = maskRect(w, h, 206, 206, 306, 306)
        val t0 = System.nanoTime()
        inp(src, w, h, mask)
        val ms = (System.nanoTime() - t0) / 1_000_000
        println("PATCHMATCH_512_100 ms=$ms")
        assertTrue(ms < 30_000, "took $ms ms")
    }
}
