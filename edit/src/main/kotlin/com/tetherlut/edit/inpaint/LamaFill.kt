package com.tetherlut.edit.inpaint

import java.util.Random
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Mạng vá LaMa: vào/ra đúng [LamaFill.SIDE]² điểm, xếp theo kênh (R, G, B). [image] trong 0..1 (điểm che = 0), [mask]
 * là 0 hoặc 1 (1 = cần vá); trả ảnh trong 0..255.
 */
fun interface LamaNet {
    fun run(image: FloatArray, mask: FloatArray): FloatArray
}

/**
 * Vá vùng lớn bằng LaMa. Mạng chỉ làm việc ở 512 px nên chạy ba bước: (1) thu vùng làm việc về 512, mạng đoán nội dung
 * (đường nét, mảng màu); (2) tìm cho mỗi mảnh vừa đoán một mảnh nền thật giống nó nhất; (3) phóng to phần mạng đoán rồi
 * cộng thêm vân mịn của đúng chỗ nền đó, nên chỗ vá vẫn nét ở cỡ ảnh gốc. Chỉ điểm bị che được ghi đè.
 */
object LamaFill {
    const val SIDE = 512
    private const val P = 7
    private const val R = P / 2
    private const val ITERS = 5

    /** Phần tiến độ khi mạng chạy xong (mạng chiếm gần hết thời gian). */
    const val NET_SHARE = 0.85f

    /** Trả ảnh đã vá (bản sao mới của [src]). Lỗi của [net] được ném nguyên ra ngoài. */
    fun fill(
        src: IntArray,
        w: Int,
        h: Int,
        mask: ByteArray,
        net: LamaNet,
        seed: Long = 1,
        isCancelled: () -> Boolean = { false },
        progress: (Float) -> Unit = {},
    ): IntArray {
        require(w > 0 && h > 0 && src.size == w * h && mask.size == w * h) { "size mismatch" }
        val out = src.copyOf()
        if (mask.none { it.toInt() != 0 }) {
            progress(1f)
            return out
        }
        fun check() {
            if (isCancelled()) throw CancellationException("lama fill cancelled")
        }
        val scale = minOf(1f, SIDE.toFloat() / max(w, h))
        val cw = (w * scale).roundToInt().coerceIn(1, SIDE)
        val ch = (h * scale).roundToInt().coerceIn(1, SIDE)
        val coarse = Coarse(src, w, h, mask, cw, ch)
        check()
        predict(coarse, net)
        check()
        progress(NET_SHARE)
        val offsets = if (scale < 1f) match(coarse, Random(seed), ::check) else null
        progress(0.95f)
        compose(src, w, h, mask, coarse, offsets, out, ::check)
        progress(1f)
        return out
    }

    /** Ảnh thu nhỏ (trung bình theo ô); ô có dù chỉ một điểm che thì tính là che. */
    private class Coarse(src: IntArray, w: Int, h: Int, mask: ByteArray, val cw: Int, val ch: Int) {
        val rgb = FloatArray(cw * ch * 3)
        val hole = BooleanArray(cw * ch)

        init {
            for (y in 0 until ch) {
                val y0 = (y.toLong() * h / ch).toInt()
                val y1 = max(y0 + 1, (((y + 1).toLong() * h + ch - 1) / ch).toInt()).coerceAtMost(h)
                for (x in 0 until cw) {
                    val x0 = (x.toLong() * w / cw).toInt()
                    val x1 = max(x0 + 1, (((x + 1).toLong() * w + cw - 1) / cw).toInt()).coerceAtMost(w)
                    var r = 0
                    var g = 0
                    var b = 0
                    var masked = false
                    for (yy in y0 until y1) for (xx in x0 until x1) {
                        val i = yy * w + xx
                        if (mask[i].toInt() != 0) masked = true
                        val p = src[i]
                        r += p shr 16 and 255
                        g += p shr 8 and 255
                        b += p and 255
                    }
                    val o = y * cw + x
                    val n = ((y1 - y0) * (x1 - x0)).toFloat()
                    hole[o] = masked
                    rgb[o * 3] = r / n
                    rgb[o * 3 + 1] = g / n
                    rgb[o * 3 + 2] = b / n
                }
            }
        }
    }

    /** Chỉ số lặp gương về trong 0 until [n]. */
    private fun mirror(i: Int, n: Int): Int {
        val m = i % (2 * n)
        return if (m < n) m else 2 * n - 1 - m
    }

    /** Chạy mạng trên khung vuông (phần thừa lặp gương) rồi chép kết quả vào các điểm che của [c]. */
    private fun predict(c: Coarse, net: LamaNet) {
        val n = SIDE * SIDE
        val image = FloatArray(n * 3)
        val m = FloatArray(n)
        for (y in 0 until SIDE) for (x in 0 until SIDE) {
            val s = mirror(y, c.ch) * c.cw + mirror(x, c.cw)
            val o = y * SIDE + x
            if (c.hole[s]) m[o] = 1f else for (k in 0..2) image[k * n + o] = c.rgb[s * 3 + k] / 255f
        }
        val res = net.run(image, m)
        check(res.size == n * 3) { "bad model output size ${res.size}" }
        for (y in 0 until c.ch) for (x in 0 until c.cw) {
            val o = y * c.cw + x
            if (!c.hole[o]) continue
            for (k in 0..2) {
                val v = res[k * n + y * SIDE + x]
                check(!v.isNaN()) { "bad model output value" }
                c.rgb[o * 3 + k] = v.coerceIn(0f, 255f)
            }
        }
    }

    /**
     * Với mỗi điểm che của [c]: chỉ số điểm nền có mảnh 7×7 xung quanh giống nhất (mảnh nền không chứa điểm che). Tìm
     * kiểu PatchMatch (lan truyền + tìm ngẫu nhiên). Null khi không có mảnh nền nào.
     */
    private fun match(c: Coarse, rnd: Random, check: () -> Unit): IntArray? {
        val w = c.cw
        val h = c.ch
        if (w < P || h < P) return null
        val valid = BooleanArray(w * h)
        val sources = IntArray(w * h)
        var ns = 0
        for (y in R until h - R) for (x in R until w - R) {
            var ok = true
            for (yy in y - R..y + R) for (xx in x - R..x + R) if (c.hole[yy * w + xx]) ok = false
            if (ok) {
                valid[y * w + x] = true
                sources[ns++] = y * w + x
            }
        }
        if (ns == 0) return null
        val best = IntArray(w * h) { -1 }
        val dist = FloatArray(w * h)

        fun distance(t: Int, s: Int, limit: Float): Float {
            // Mảnh đích gần mép ảnh được kẹp vào trong; mảnh nguồn luôn nằm trọn trong ảnh.
            val tx = t % w
            val ty = t / w
            var d = 0f
            for (j in -R..R) {
                val a = (ty + j).coerceIn(0, h - 1) * w
                val b = (s + j * w - R) * 3
                for (i in -R..R) {
                    val p = (a + (tx + i).coerceIn(0, w - 1)) * 3
                    val q = b + (i + R) * 3
                    val dr = c.rgb[p] - c.rgb[q]
                    val dg = c.rgb[p + 1] - c.rgb[q + 1]
                    val db = c.rgb[p + 2] - c.rgb[q + 2]
                    d += dr * dr + dg * dg + db * db
                }
                if (d >= limit) return d
            }
            return d
        }

        fun attempt(t: Int, s: Int) {
            if (s < 0 || s >= valid.size || !valid[s]) return
            val d = distance(t, s, dist[t])
            if (d < dist[t]) {
                dist[t] = d
                best[t] = s
            }
        }
        for (t in 0 until w * h) if (c.hole[t]) {
            best[t] = sources[rnd.nextInt(ns)]
            dist[t] = distance(t, best[t], Float.MAX_VALUE)
        }
        for (iter in 0 until ITERS) {
            val dir = if (iter % 2 == 0) 1 else -1
            for (n in 0 until h) {
                check()
                val y = if (dir > 0) n else h - 1 - n
                for (m in 0 until w) {
                    val x = if (dir > 0) m else w - 1 - m
                    val t = y * w + x
                    if (!c.hole[t]) continue
                    if (x - dir in 0 until w && c.hole[t - dir]) attempt(t, best[t - dir] + dir)
                    if (y - dir in 0 until h && c.hole[t - dir * w]) attempt(t, best[t - dir * w] + dir * w)
                    val bx = best[t] % w
                    val by = best[t] / w
                    var r = max(w, h)
                    while (r >= 1) {
                        val sx = (bx + rnd.nextInt(2 * r + 1) - r).coerceIn(0, w - 1)
                        val sy = (by + rnd.nextInt(2 * r + 1) - r).coerceIn(0, h - 1)
                        attempt(t, sy * w + sx)
                        r = r shr 1
                    }
                }
            }
        }
        return best
    }

    /** Ghi điểm che của [out] = phần mạng đoán phóng to + vân mịn (điểm nền thật - nền thu nhỏ rồi phóng to). */
    private fun compose(
        src: IntArray, w: Int, h: Int, mask: ByteArray, c: Coarse, offsets: IntArray?, out: IntArray, check: () -> Unit,
    ) {
        val kx = w.toFloat() / c.cw
        val ky = h.toFloat() / c.ch
        val base = FloatArray(3)
        val soft = FloatArray(3)
        for (y in 0 until h) {
            check()
            val cy = (((y + 0.5f) / ky).toInt()).coerceIn(0, c.ch - 1)
            for (x in 0 until w) {
                val i = y * w + x
                if (mask[i].toInt() == 0) continue
                sample(c, x, y, kx, ky, base)
                if (offsets != null) {
                    val cx = (((x + 0.5f) / kx).toInt()).coerceIn(0, c.cw - 1)
                    val s = offsets[cy * c.cw + cx]
                    if (s >= 0) {
                        val qx = (x + ((s % c.cw - cx) * kx).roundToInt()).coerceIn(0, w - 1)
                        val qy = (y + ((s / c.cw - cy) * ky).roundToInt()).coerceIn(0, h - 1)
                        val q = src[qy * w + qx]
                        if (mask[qy * w + qx].toInt() == 0) {
                            sample(c, qx, qy, kx, ky, soft)
                            base[0] += (q shr 16 and 255) - soft[0]
                            base[1] += (q shr 8 and 255) - soft[1]
                            base[2] += (q and 255) - soft[2]
                        }
                    }
                }
                val r = base[0].roundToInt().coerceIn(0, 255)
                val g = base[1].roundToInt().coerceIn(0, 255)
                val b = base[2].roundToInt().coerceIn(0, 255)
                out[i] = (src[i] and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or b
            }
        }
    }

    /** Màu song tuyến của ảnh thu nhỏ tại điểm (x, y) của ảnh lớn. */
    private fun sample(c: Coarse, x: Int, y: Int, kx: Float, ky: Float, out: FloatArray) {
        val fx = ((x + 0.5f) / kx - 0.5f).coerceIn(0f, (c.cw - 1).toFloat())
        val fy = ((y + 0.5f) / ky - 0.5f).coerceIn(0f, (c.ch - 1).toFloat())
        val x0 = fx.toInt()
        val y0 = fy.toInt()
        val x1 = minOf(x0 + 1, c.cw - 1)
        val y1 = minOf(y0 + 1, c.ch - 1)
        val tx = fx - x0
        val ty = fy - y0
        val a = (y0 * c.cw + x0) * 3
        val b = (y0 * c.cw + x1) * 3
        val d = (y1 * c.cw + x0) * 3
        val e = (y1 * c.cw + x1) * 3
        for (k in 0..2) {
            out[k] = (c.rgb[a + k] * (1 - tx) + c.rgb[b + k] * tx) * (1 - ty) + (c.rgb[d + k] * (1 - tx) + c.rgb[e + k] * tx) * ty
        }
    }
}
