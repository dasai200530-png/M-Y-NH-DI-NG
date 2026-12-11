package com.tetherlut.edit.inpaint

import java.util.Random
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max

/**
 * Vá vùng bị che bằng PatchMatch đa tầng (kế hoạch 4, mục 8): kim tự tháp đến khi cạnh ngắn ≤ 32,
 * mảnh 7×7, 5 vòng mỗi tầng (lan truyền + tìm ngẫu nhiên), bỏ phiếu bằng trung bình có trọng số.
 * Nguồn mảnh chỉ lấy từ cửa sổ 7×7 hoàn toàn không bị che. Chỉ điểm bị che được ghi đè.
 */
object PatchMatch {
    private const val P = 7
    private const val ITERS = 5
    private const val MIN_SIDE = 32

    fun inpaint(
        src: IntArray,
        w: Int,
        h: Int,
        mask: ByteArray,
        seed: Long = 1,
        isCancelled: () -> Boolean = { false },
        progress: (Float) -> Unit = {},
    ): IntArray {
        require(src.size == w * h && mask.size == w * h) { "size mismatch" }
        val out = src.copyOf()
        if (w < P || h < P || mask.none { it.toInt() != 0 }) {
            progress(1f)
            return out
        }
        fun check() {
            if (isCancelled()) throw CancellationException("inpaint cancelled")
        }

        // Kim tự tháp: tầng 0 = thô nhất.
        val levels = ArrayList<Level>()
        var cur = Level(w, h, FloatArray(w * h * 3).also { f ->
            for (i in 0 until w * h) {
                val p = src[i]
                f[i * 3] = (p shr 16 and 255).toFloat()
                f[i * 3 + 1] = (p shr 8 and 255).toFloat()
                f[i * 3 + 2] = (p and 255).toFloat()
            }
        }, BooleanArray(w * h) { mask[it].toInt() != 0 })
        levels.add(cur)
        while (minOf(cur.w, cur.h) > MIN_SIDE) {
            check()
            cur = cur.down()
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
        for (lv in levels) {
            val state = LevelState(lv, rnd)
            if (state.sources.isEmpty()) {
                // Không có mảnh nguồn hợp lệ ở tầng này: giữ nguyên các tầng còn lại.
                prev = null
                prevNnf = null
                step += ITERS
                continue
            }
            state.initColors(prev)
            state.initNnf(prev, prevNnf)
            for (it in 0 until ITERS) {
                val forward = it % 2 == 0
                state.iterate(forward, ::check) { row -> report(row * 0.9f) }
                state.vote(::check)
                step++
                report(0f)
            }
            prev = lv.also { l -> System.arraycopy(state.cur, 0, l.rgb, 0, l.rgb.size) }
            prevNnf = state.nnf
        }

        val fin = levels.last()
        if (fin.w == w && fin.h == h) {
            for (i in 0 until w * h) if (mask[i].toInt() != 0) {
                val r = fin.rgb[i * 3].toInt().coerceIn(0, 255)
                val g = fin.rgb[i * 3 + 1].toInt().coerceIn(0, 255)
                val b = fin.rgb[i * 3 + 2].toInt().coerceIn(0, 255)
                out[i] = (src[i] and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or b
            }
        }
        progress(1f)
        return out
    }

    private class Level(val w: Int, val h: Int, val rgb: FloatArray, val hole: BooleanArray) {
        fun down(): Level {
            val nw = (w + 1) / 2
            val nh = (h + 1) / 2
            val c = FloatArray(nw * nh * 3)
            val hl = BooleanArray(nw * nh)
            for (y in 0 until nh) for (x in 0 until nw) {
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
            return Level(nw, nh, c, hl)
        }
    }

    private class LevelState(val lv: Level, val rnd: Random) {
        val w = lv.w
        val h = lv.h
        val gw = w - P + 1
        val gh = h - P + 1
        val cur = lv.rgb.copyOf()
        val isTarget = BooleanArray(gw * gh)
        val validSrc = BooleanArray(gw * gh)
        val targets: IntArray
        val sources: IntArray
        val nnf = IntArray(gw * gh) // chỉ số lưới nguồn
        val dist = FloatArray(gw * gh)

        init {
            // Tích phân số điểm che để biết cửa sổ có che hay không.
            val integ = IntArray((w + 1) * (h + 1))
            for (y in 0 until h) {
                var row = 0
                for (x in 0 until w) {
                    row += if (lv.hole[y * w + x]) 1 else 0
                    integ[(y + 1) * (w + 1) + x + 1] = integ[y * (w + 1) + x + 1] + row
                }
            }
            val t = ArrayList<Int>()
            val s = ArrayList<Int>()
            for (y in 0 until gh) for (x in 0 until gw) {
                val c = integ[(y + P) * (w + 1) + x + P] - integ[y * (w + 1) + x + P] -
                    integ[(y + P) * (w + 1) + x] + integ[y * (w + 1) + x]
                val i = y * gw + x
                if (c > 0) {
                    isTarget[i] = true
                    t.add(i)
                } else {
                    validSrc[i] = true
                    s.add(i)
                }
            }
            targets = t.toIntArray()
            sources = s.toIntArray()
        }

        fun initColors(prev: Level?) {
            // Điểm che: nâng màu từ tầng thô hơn, hoặc trung bình các điểm không che.
            var mr = 0.0
            var mg = 0.0
            var mb = 0.0
            var n = 0
            for (i in 0 until w * h) if (!lv.hole[i]) {
                mr += cur[i * 3]
                mg += cur[i * 3 + 1]
                mb += cur[i * 3 + 2]
                n++
            }
            for (y in 0 until h) for (x in 0 until w) {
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

        fun randomSource() = sources[rnd.nextInt(sources.size)]

        fun initNnf(prev: Level?, prevNnf: IntArray?) {
            val pgw = if (prev != null) prev.w - P + 1 else 0
            val pgh = if (prev != null) prev.h - P + 1 else 0
            for (i in targets) {
                val x = i % gw
                val y = i / gw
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
            val rows = (0 until gh).let { if (forward) it else it.reversed() }
            val maxR = max(w, h)
            val dir = if (forward) 1 else -1
            var done = 0
            for (y in rows) {
                check()
                val xs = if (forward) 0 until gw else (gw - 1 downTo 0)
                for (x in xs) {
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
                done++
                rowProgress(done.toFloat() / gh)
            }
        }

        /** Bỏ phiếu: màu điểm che = trung bình có trọng số của mọi mảnh phủ nó. */
        fun vote(check: () -> Unit) {
            val acc = FloatArray(w * h * 3)
            val wsum = FloatArray(w * h)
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
