package com.tetherlut.edit.inpaint

import java.util.Random
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Vá vùng bị che bằng PatchMatch đa tầng (kế hoạch 4, mục 8): kim tự tháp đến khi cạnh ngắn ≤ 32,
 * mảnh 7×7, 5 vòng mỗi tầng (lan truyền + tìm ngẫu nhiên), bỏ phiếu bằng trung bình có trọng số.
 * Nguồn mảnh chỉ lấy từ cửa sổ 7×7 hoàn toàn không bị che. Chỉ điểm bị che được ghi đè.
 * Bỏ phiếu là lấy trung bình nên làm nhạt vân nền; ở tầng mịn nhất, [LevelState.detail] trả lại vân từ mảnh khớp nhất.
 */
object PatchMatch {
    private const val P = 7
    private const val ITERS = 5
    private const val MIN_SIDE = 32

    /** Nhân nhị thức dài [P], tổng 1. */
    private val SOFT = floatArrayOf(1f, 6f, 15f, 20f, 15f, 6f, 1f).map { it / 64f }.toFloatArray()

    /**
     * Trả về ảnh đã vá (bản sao mới của [src]; mặt nạ rỗng thì giống hệt [src]), hoặc **null** khi không có
     * mảnh nguồn hợp lệ nào (ảnh nhỏ hơn 7 px, hoặc mặt nạ che gần hết ảnh nên không còn cửa sổ 7×7
     * nào không bị che). Người gọi nên báo cho người dùng.
     */
    fun inpaint(
        src: IntArray,
        w: Int,
        h: Int,
        mask: ByteArray,
        seed: Long = 1,
        isCancelled: () -> Boolean = { false },
        progress: (Float) -> Unit = {},
    ): IntArray? {
        require(src.size == w * h && mask.size == w * h) { "size mismatch" }
        val out = src.copyOf()
        if (mask.none { it.toInt() != 0 }) {
            progress(1f)
            return out
        }
        if (w < P || h < P) return null
        fun check() {
            if (isCancelled()) throw CancellationException("inpaint cancelled")
        }

        val hole0 = BooleanArray(w * h) { mask[it].toInt() != 0 }
        if (!hasValidWindow(hole0, w, h)) return null

        // Kim tự tháp: tầng 0 = thô nhất.
        val levels = ArrayList<Level>()
        val rgb0 = FloatArray(w * h * 3)
        for (y in 0 until h) {
            check()
            for (x in 0 until w) {
                val i = y * w + x
                val p = src[i]
                rgb0[i * 3] = (p shr 16 and 255).toFloat()
                rgb0[i * 3 + 1] = (p shr 8 and 255).toFloat()
                rgb0[i * 3 + 2] = (p and 255).toFloat()
            }
        }
        var cur = Level(w, h, rgb0, hole0)
        levels.add(cur)
        while (minOf(cur.w, cur.h) > MIN_SIDE) {
            cur = cur.down(::check)
            levels.add(cur)
        }
        levels.reverse()

        val rnd = Random(seed)
        val total = levels.size * ITERS
        var step = 0
        var lastProgress = 0f
        fun report(frac: Float) {
            val v = ((step + frac) / total).coerceIn(lastProgress, 1f)
            lastProgress = v
            progress(v)
        }

        var prev: Level? = null
        var prevNnf: IntArray? = null
        val fin = levels.last()
        var filled = fin.rgb
        for (lv in levels) {
            val state = LevelState(lv, rnd, ::check)
            if (state.sources.isEmpty()) {
                // Tầng thô không còn nguồn hợp lệ: bỏ qua, tầng mịn hơn tự khởi tạo.
                prev = null
                prevNnf = null
                step += ITERS
                continue
            }
            state.initColors(prev, ::check)
            state.initNnf(prev, prevNnf, ::check)
            for (it in 0 until ITERS) {
                state.iterate(it % 2 == 0, ::check) { row -> report(row * 0.9f) }
                state.vote(::check)
                step++
                report(0f)
            }
            if (lv === fin) filled = state.detail(::check)
            prev = lv
            prevNnf = state.nnf // chỉ giữ NNF; phần còn lại của state được thu hồi.
        }

        for (i in 0 until w * h) if (hole0[i]) {
            val r = filled[i * 3].roundToInt().coerceIn(0, 255)
            val g = filled[i * 3 + 1].roundToInt().coerceIn(0, 255)
            val b = filled[i * 3 + 2].roundToInt().coerceIn(0, 255)
            out[i] = (src[i] and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or b
        }
        progress(1f)
        return out
    }

    private fun integral(hole: BooleanArray, w: Int, h: Int): IntArray {
        val integ = IntArray((w + 1) * (h + 1))
        for (y in 0 until h) {
            var row = 0
            for (x in 0 until w) {
                row += if (hole[y * w + x]) 1 else 0
                integ[(y + 1) * (w + 1) + x + 1] = integ[y * (w + 1) + x + 1] + row
            }
        }
        return integ
    }

    private fun windowCount(integ: IntArray, w: Int, x: Int, y: Int) =
        integ[(y + P) * (w + 1) + x + P] - integ[y * (w + 1) + x + P] -
            integ[(y + P) * (w + 1) + x] + integ[y * (w + 1) + x]

    private fun hasValidWindow(hole: BooleanArray, w: Int, h: Int): Boolean {
        val integ = integral(hole, w, h)
        for (y in 0..h - P) for (x in 0..w - P) if (windowCount(integ, w, x, y) == 0) return true
        return false
    }

    /** Tầng ảnh. [rgb] cũng là bộ đệm làm việc: chỉ điểm che bị ghi đè. */
    private class Level(val w: Int, val h: Int, val rgb: FloatArray, val hole: BooleanArray) {
        fun down(check: () -> Unit): Level {
            val nw = (w + 1) / 2
            val nh = (h + 1) / 2
            val c = FloatArray(nw * nh * 3)
            val hl = BooleanArray(nw * nh)
            for (y in 0 until nh) {
                check()
                for (x in 0 until nw) {
                    var n = 0
                    var r = 0f
                    var g = 0f
                    var b = 0f
                    var any = false
                    for (dy in 0..1) for (dx in 0..1) {
                        val sx = minOf(w - 1, x * 2 + dx)
                        val sy = minOf(h - 1, y * 2 + dy)
                        val i = sy * w + sx
                        if (hole[i]) {
                            any = true
                        } else {
                            n++
                            r += rgb[i * 3]
                            g += rgb[i * 3 + 1]
                            b += rgb[i * 3 + 2]
                        }
                    }
                    val o = y * nw + x
                    hl[o] = any
                    if (n > 0) {
                        c[o * 3] = r / n
                        c[o * 3 + 1] = g / n
                        c[o * 3 + 2] = b / n
                    }
                }
            }
            return Level(nw, nh, c, hl)
        }
    }

    private class LevelState(val lv: Level, val rnd: Random, check: () -> Unit) {
        val w = lv.w
        val h = lv.h
        val gw = w - P + 1
        val gh = h - P + 1
        val cur = lv.rgb
        val isTarget = BooleanArray(gw * gh)
        val validSrc = BooleanArray(gw * gh)
        val targets: IntArray
        val sources: IntArray
        val nnf = IntArray(gw * gh) // chỉ số lưới nguồn
        val dist = FloatArray(gw * gh)
        private var acc: FloatArray? = null
        private var wsum: FloatArray? = null

        init {
            val integ = integral(lv.hole, w, h)
            var nt = 0
            var ns = 0
            for (y in 0 until gh) {
                check()
                for (x in 0 until gw) {
                    val i = y * gw + x
                    if (windowCount(integ, w, x, y) > 0) {
                        isTarget[i] = true
                        nt++
                    } else {
                        validSrc[i] = true
                        ns++
                    }
                }
            }
            targets = IntArray(nt)
            sources = IntArray(ns)
            var a = 0
            var b = 0
            for (i in 0 until gw * gh) if (isTarget[i]) targets[a++] = i else sources[b++] = i
        }

        fun initColors(prev: Level?, check: () -> Unit) {
            // Điểm che: nâng màu từ tầng thô hơn, hoặc trung bình các điểm không che.
            var mr = 0.0
            var mg = 0.0
            var mb = 0.0
            var n = 0
            for (y in 0 until h) {
                check()
                for (x in 0 until w) {
                    val i = y * w + x
                    if (!lv.hole[i]) {
                        mr += cur[i * 3]
                        mg += cur[i * 3 + 1]
                        mb += cur[i * 3 + 2]
                        n++
                    }
                }
            }
            for (y in 0 until h) {
                check()
                for (x in 0 until w) {
                    val i = y * w + x
                    if (!lv.hole[i]) continue
                    if (prev != null) {
                        val j = minOf(prev.h - 1, y / 2) * prev.w + minOf(prev.w - 1, x / 2)
                        cur[i * 3] = prev.rgb[j * 3]
                        cur[i * 3 + 1] = prev.rgb[j * 3 + 1]
                        cur[i * 3 + 2] = prev.rgb[j * 3 + 2]
                    } else if (n > 0) {
                        cur[i * 3] = (mr / n).toFloat()
                        cur[i * 3 + 1] = (mg / n).toFloat()
                        cur[i * 3 + 2] = (mb / n).toFloat()
                    }
                }
            }
        }

        fun randomSource() = sources[rnd.nextInt(sources.size)]

        fun initNnf(prev: Level?, prevNnf: IntArray?, check: () -> Unit) {
            val pgw = if (prev != null) prev.w - P + 1 else 0
            val pgh = if (prev != null) prev.h - P + 1 else 0
            var lastRow = -1
            for (i in targets) {
                val x = i % gw
                val y = i / gw
                if (y != lastRow) {
                    check()
                    lastRow = y
                }
                var s = -1
                if (prev != null && prevNnf != null && pgw > 0) {
                    val pi = minOf(pgh - 1, y / 2) * pgw + minOf(pgw - 1, x / 2)
                    val ps = prevNnf[pi]
                    val sx = (ps % pgw) * 2 + (x and 1)
                    val sy = (ps / pgw) * 2 + (y and 1)
                    if (sx < gw && sy < gh && validSrc[sy * gw + sx]) s = sy * gw + sx
                }
                nnf[i] = if (s >= 0) s else randomSource()
                dist[i] = distance(i, nnf[i], Float.MAX_VALUE)
            }
        }

        fun distance(t: Int, s: Int, limit: Float): Float {
            val tx = t % gw
            val ty = t / gw
            val sx = s % gw
            val sy = s / gw
            var d = 0f
            for (py in 0 until P) {
                var a = ((ty + py) * w + tx) * 3
                var b = ((sy + py) * w + sx) * 3
                for (k in 0 until P * 3) {
                    val e = cur[a++] - cur[b++]
                    d += e * e
                }
                if (d >= limit) return d
            }
            return d
        }

        private fun tryCandidate(t: Int, s: Int) {
            if (s < 0 || s >= validSrc.size || !validSrc[s]) return
            val d = distance(t, s, dist[t])
            if (d < dist[t]) {
                dist[t] = d
                nnf[t] = s
            }
        }

        fun iterate(forward: Boolean, check: () -> Unit, rowProgress: (Float) -> Unit) {
            val maxR = max(w, h)
            val dir = if (forward) 1 else -1
            for (n in 0 until gh) {
                val y = if (forward) n else gh - 1 - n
                check()
                for (m in 0 until gw) {
                    val x = if (forward) m else gw - 1 - m
                    val t = y * gw + x
                    if (!isTarget[t]) continue
                    // Lan truyền từ láng giềng đã xử lý.
                    val nx = x - dir
                    val ny = y - dir
                    if (nx in 0 until gw && isTarget[y * gw + nx]) {
                        val s = nnf[y * gw + nx]
                        if (s % gw + dir in 0 until gw) tryCandidate(t, s + dir)
                    }
                    if (ny in 0 until gh && isTarget[ny * gw + x]) {
                        val s = nnf[ny * gw + x]
                        if (s / gw + dir in 0 until gh) tryCandidate(t, s + dir * gw)
                    }
                    // Tìm ngẫu nhiên quanh nguồn hiện tại, bán kính giảm dần.
                    val bs = nnf[t]
                    val bx = bs % gw
                    val by = bs / gw
                    var r = maxR
                    while (r >= 1) {
                        val cx = (bx + rnd.nextInt(2 * r + 1) - r).coerceIn(0, gw - 1)
                        val cy = (by + rnd.nextInt(2 * r + 1) - r).coerceIn(0, gh - 1)
                        tryCandidate(t, cy * gw + cx)
                        r = r shr 1
                    }
                }
                rowProgress((n + 1).toFloat() / gh)
            }
        }

        /**
         * Bản sao của ảnh, trong đó mỗi điểm che = phần mềm của ảnh đã bỏ phiếu + vân (điểm - phần mềm) của đúng một điểm
         * nguồn, lấy theo mảnh khớp nhất có tâm tại điểm đó. Màu và đường nét lớn vẫn liền mạch nhờ bỏ phiếu, còn vân thì
         * nguyên độ nét như nền thật.
         */
        fun detail(check: () -> Unit): FloatArray {
            val out = cur.copyOf()
            val low = FloatArray(3)
            val srcLow = FloatArray(3)
            for (y in 0 until h) {
                check()
                for (x in 0 until w) {
                    val o = y * w + x
                    if (!lv.hole[o]) continue
                    val tx = (x - P / 2).coerceIn(0, gw - 1)
                    val ty = (y - P / 2).coerceIn(0, gh - 1)
                    val s = nnf[ty * gw + tx]
                    val sx = s % gw + x - tx
                    val sy = s / gw + y - ty
                    soft(x, y, low)
                    soft(sx, sy, srcLow)
                    val q = (sy * w + sx) * 3
                    for (c in 0 until 3) out[o * 3 + c] = low[c] + cur[q + c] - srcLow[c]
                }
            }
            return out
        }

        /** Phần mềm của ảnh tại (x, y): nhân nhị thức 7 × 7, mép lặp lại. */
        private fun soft(x: Int, y: Int, out: FloatArray) {
            out.fill(0f)
            for (j in SOFT.indices) {
                val row = (y + j - P / 2).coerceIn(0, h - 1) * w
                for (i in SOFT.indices) {
                    val k = SOFT[i] * SOFT[j]
                    val q = (row + (x + i - P / 2).coerceIn(0, w - 1)) * 3
                    out[0] += k * cur[q]
                    out[1] += k * cur[q + 1]
                    out[2] += k * cur[q + 2]
                }
            }
        }

        /** Bỏ phiếu: màu điểm che = trung bình có trọng số của mọi mảnh phủ nó. */
        fun vote(check: () -> Unit) {
            val acc = this.acc ?: FloatArray(w * h * 3).also { this.acc = it }
            val wsum = this.wsum ?: FloatArray(w * h).also { this.wsum = it }
            acc.fill(0f)
            wsum.fill(0f)
            var lastRow = -1
            for (t in targets) {
                val ty = t / gw
                if (ty != lastRow) {
                    check()
                    lastRow = ty
                }
                val tx = t % gw
                val s = nnf[t]
                val sx = s % gw
                val sy = s / gw
                val wt = 1f / (1f + dist[t] / (P * P * 3f * 100f))
                for (py in 0 until P) for (px in 0 until P) {
                    val o = (ty + py) * w + tx + px
                    if (!lv.hole[o]) continue
                    val q = ((sy + py) * w + sx + px) * 3
                    acc[o * 3] += wt * cur[q]
                    acc[o * 3 + 1] += wt * cur[q + 1]
                    acc[o * 3 + 2] += wt * cur[q + 2]
                    wsum[o] += wt
                }
            }
            for (o in 0 until w * h) if (lv.hole[o] && wsum[o] > 0f) {
                cur[o * 3] = acc[o * 3] / wsum[o]
                cur[o * 3 + 1] = acc[o * 3 + 1] / wsum[o]
                cur[o * 3 + 2] = acc[o * 3 + 2] / wsum[o]
            }
            // Khoảng cách đã cũ sau khi đổi màu: tính lại.
            for (t in targets) dist[t] = distance(t, nnf[t], Float.MAX_VALUE)
        }
    }
}
