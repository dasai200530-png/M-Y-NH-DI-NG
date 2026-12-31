package com.tetherlut.edit.beauty

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Kéo đường viền người của [CategoryMask] về đúng mép trong ảnh. Bộ tách của MediaPipe chỉ chạy ở 256 × 256 nên viền lệch
 * vài điểm ảnh và lượn bậc; ở đây dùng guided filter dẫn hướng bằng màu (He và cộng sự, 2010) để hỏi lại từng điểm gần
 * viền: màu của nó giống phía người hay phía nền.
 *
 * Chỉ các điểm cách viền tối đa [BAND] mới có thể đổi, và chỉ khi ảnh cho bằng chứng rõ ([EVIDENCE]): chỗ người và nền trùng
 * màu thì giữ nguyên mặt nạ cũ, nên ngón tay hay dây áo mảnh trên nền giống màu không bị xóa mất.
 */
object MaskRefine {
    /** Cạnh dài tối đa của lưới làm việc (và của mặt nạ trả về); đủ mịn mà vẫn nhẹ trên điện thoại. */
    const val MAX_EDGE = 1024

    /** Bán kính cửa sổ lọc, cũng là khoảng cách xa nhất tới viền cũ mà một điểm được đổi. Khoảng 3,5 ô của model. */
    const val BAND = 14

    private const val EPS = 5e-4f

    /** Lượt hai bắt đầu từ viền đã sửa của lượt một, nên gỡ được cả chỗ model lệch nhiều. */
    private const val PASSES = 2

    /** Bản lọc theo màu phải lệch bản chỉ làm mờ ít nhất chừng này thì mới đổi một điểm. */
    private const val EVIDENCE = 0.12f

    /** [argb] là ảnh đã phân tích ([w] × [h]); mặt nạ [cat] có thể khác cỡ. */
    fun refine(cat: CategoryMask, argb: IntArray, w: Int, h: Int): CategoryMask {
        require(argb.size.toLong() == w.toLong() * h) { "image size mismatch" }
        val scale = min(1f, MAX_EDGE.toFloat() / max(w, h))
        val gw = max(1, (w * scale).roundToInt())
        val gh = max(1, (h * scale).roundToInt())
        val cls = resample(cat, gw, gh)
        if (cls.all { it.toInt() == 0 } || cls.none { it.toInt() == 0 }) return CategoryMask(gw, gh, cls)

        val n = gw * gh
        fun blur(a: FloatArray) = a.also { SkinMask.boxBlur(it, gw, gh, BAND) }
        val r = FloatArray(n)
        val g = FloatArray(n)
        val b = FloatArray(n)
        downscale(argb, w, h, r, g, b, gw, gh)
        fun mean(x: FloatArray, y: FloatArray) = blur(FloatArray(n) { x[it] * y[it] })
        val mr = blur(r.copyOf())
        val mg = blur(g.copyOf())
        val mb = blur(b.copyOf())
        // Hiệp phương sai màu trong từng cửa sổ (không phụ thuộc mặt nạ nên chỉ tính một lần).
        val rr = mean(r, r)
        val rg = mean(r, g)
        val rb = mean(r, b)
        val gg = mean(g, g)
        val gb = mean(g, b)
        val bb = mean(b, b)
        for (i in 0 until n) {
            rr[i] += EPS - mr[i] * mr[i]
            rg[i] -= mr[i] * mg[i]
            rb[i] -= mr[i] * mb[i]
            gg[i] += EPS - mg[i] * mg[i]
            gb[i] -= mg[i] * mb[i]
            bb[i] += EPS - mb[i] * mb[i]
        }

        val person = BooleanArray(n) { cls[it].toInt() != 0 }
        var band: BooleanArray? = null
        repeat(PASSES) {
            val p = FloatArray(n) { i -> if (person[i]) 1f else 0f }
            val ar = mean(p, r)
            val ag = mean(p, g)
            val ab = mean(p, b)
            val mp = blur(p)
            val near = band ?: BooleanArray(n) { i -> mp[i] > 1e-4f && mp[i] < 1f - 1e-4f }.also { band = it }
            // Mỗi cửa sổ: p ~ a . màu + c, giải hệ 3 x 3 đối xứng.
            val c = FloatArray(n)
            for (i in 0 until n) {
                val c0 = ar[i] - mp[i] * mr[i]
                val c1 = ag[i] - mp[i] * mg[i]
                val c2 = ab[i] - mp[i] * mb[i]
                val i00 = gg[i] * bb[i] - gb[i] * gb[i]
                val i01 = rb[i] * gb[i] - rg[i] * bb[i]
                val i02 = rg[i] * gb[i] - rb[i] * gg[i]
                val i11 = rr[i] * bb[i] - rb[i] * rb[i]
                val i12 = rg[i] * rb[i] - rr[i] * gb[i]
                val i22 = rr[i] * gg[i] - rg[i] * rg[i]
                val det = rr[i] * i00 + rg[i] * i01 + rb[i] * i02
                val k = if (det > 0f) 1f / det else 0f
                ar[i] = (i00 * c0 + i01 * c1 + i02 * c2) * k
                ag[i] = (i01 * c0 + i11 * c1 + i12 * c2) * k
                ab[i] = (i02 * c0 + i12 * c1 + i22 * c2) * k
                c[i] = mp[i] - ar[i] * mr[i] - ag[i] * mg[i] - ab[i] * mb[i]
            }
            blur(ar)
            blur(ag)
            blur(ab)
            blur(c)
            val plain = blur(mp)
            for (i in 0 until n) {
                if (!near[i]) continue
                val q = ar[i] * r[i] + ag[i] * g[i] + ab[i] * b[i] + c[i]
                if (person[i] && q < 0.5f && plain[i] - q > EVIDENCE) person[i] = false
                else if (!person[i] && q > 0.5f && q - plain[i] > EVIDENCE) person[i] = true
            }
        }
        val out = cls.copyOf()
        for (y in 0 until gh) for (x in 0 until gw) {
            val i = y * gw + x
            val was = cls[i].toInt() != 0
            if (person[i] == was || lonely(person, gw, gh, x, y)) continue
            out[i] = if (person[i]) nearestClass(cls, gw, gh, x, y) else 0
        }
        return CategoryMask(gw, gh, out)
    }

    /** Điểm vừa đổi mà hầu hết hàng xóm không cùng phía: nhiễu, bỏ qua. */
    private fun lonely(person: BooleanArray, w: Int, h: Int, x: Int, y: Int): Boolean {
        val v = person[y * w + x]
        var same = 0
        for (yy in max(0, y - 1)..min(h - 1, y + 1)) for (xx in max(0, x - 1)..min(w - 1, x + 1)) {
            if (person[yy * w + xx] == v) same++
        }
        return same <= 3 // tính cả chính nó
    }

    /** Lớp của điểm người gần nhất (8 hướng); điểm đổi luôn cách viền không quá [BAND]. */
    private fun nearestClass(cls: ByteArray, w: Int, h: Int, x: Int, y: Int): Byte {
        for (r in 1..2 * BAND) for (dy in -1..1) for (dx in -1..1) {
            val xx = x + dx * r
            val yy = y + dy * r
            if (xx !in 0 until w || yy !in 0 until h) continue
            val c = cls[yy * w + xx]
            if (c.toInt() != 0) return c
        }
        return OTHER
    }

    private const val OTHER: Byte = 5

    private fun resample(cat: CategoryMask, w: Int, h: Int): ByteArray {
        if (cat.w == w && cat.h == h) return cat.data.copyOf()
        return ByteArray(w * h) {
            val sx = min(cat.w - 1, ((it % w + 0.5f) * cat.w / w).toInt())
            val sy = min(cat.h - 1, ((it / w + 0.5f) * cat.h / h).toInt())
            cat.data[sy * cat.w + sx]
        }
    }

    /** Thu ảnh về lưới bằng trung bình ô, màu 0..1. */
    private fun downscale(argb: IntArray, w: Int, h: Int, r: FloatArray, g: FloatArray, b: FloatArray, gw: Int, gh: Int) {
        for (y in 0 until gh) {
            val y0 = (y.toLong() * h / gh).toInt()
            val y1 = max(y0 + 1, ((y + 1L) * h / gh).toInt())
            for (x in 0 until gw) {
                val x0 = (x.toLong() * w / gw).toInt()
                val x1 = max(x0 + 1, ((x + 1L) * w / gw).toInt())
                var sr = 0
                var sg = 0
                var sb = 0
                for (yy in y0 until y1) for (xx in x0 until x1) {
                    val c = argb[yy * w + xx]
                    sr += c shr 16 and 255
                    sg += c shr 8 and 255
                    sb += c and 255
                }
                val k = 1f / (255f * (y1 - y0) * (x1 - x0))
                val o = y * gw + x
                r[o] = sr * k
                g[o] = sg * k
                b[o] = sb * k
            }
        }
    }
}
