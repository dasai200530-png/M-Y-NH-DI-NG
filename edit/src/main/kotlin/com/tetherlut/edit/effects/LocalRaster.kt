package com.tetherlut.edit.effects

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.serialization.Serializable

/** [PAINT] tô bằng cọ, [FILL] khoanh một vòng rồi lấy cả bên trong, [ERASE] tẩy. */
@Serializable
enum class StrokeMode { PAINT, FILL, ERASE }

/**
 * Một nét vẽ vùng. [r] = bán kính cọ theo cạnh dài của ảnh. [path] = các điểm, mỗi điểm 4 ký tự (hai số 12 bit), để buổi
 * chụp và lịch sử hoàn tác không phình ra.
 */
@Serializable
data class LocalStroke(val mode: StrokeMode, val r: Float, val path: String) {
    /** Các điểm xen kẽ u, v (0..1). */
    fun points(): FloatArray {
        val n = path.length / 4
        val out = FloatArray(2 * n)
        for (i in 0 until n) {
            fun d(k: Int) = ALPHABET.indexOf(path[4 * i + k]).coerceAtLeast(0)
            out[2 * i] = (d(0) * 64 + d(1)) / 4095f
            out[2 * i + 1] = (d(2) * 64 + d(3)) / 4095f
        }
        return out
    }

    companion object {
        const val MIN_R = 0.004f
        const val MAX_R = 0.2f
        const val MAX_POINTS = 600
        private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

        /** Nét từ các điểm xen kẽ u, v; quá dài thì bỏ bớt điểm đều tay, hai đầu vẫn còn. null khi không có điểm nào. */
        fun of(mode: StrokeMode, r: Float, uv: FloatArray): LocalStroke? {
            val n = uv.size / 2
            if (n == 0 || !r.isFinite()) return null
            val keep = min(n, MAX_POINTS)
            val sb = StringBuilder(4 * keep)
            for (k in 0 until keep) {
                val i = if (keep == 1) 0 else ((n - 1).toLong() * k / (keep - 1)).toInt()
                for (c in 0..1) {
                    val x = uv[2 * i + c]
                    val q = ((if (x.isNaN()) 0f else x.coerceIn(0f, 1f)) * 4095f).roundToInt()
                    sb.append(ALPHABET[q shr 6]).append(ALPHABET[q and 63])
                }
            }
            return LocalStroke(mode, r.coerceIn(MIN_R, MAX_R), sb.toString())
        }
    }
}

/**
 * Các vùng tự vẽ của một ảnh trên lưới [w] x [h], mỗi vùng một kênh của [rgba]. Giá trị = khoảng cách vào tới mép vùng
 * chia cho bán kính cọ nhỏ nhất, kẹp 0..1: mép luôn mềm đều, không lộ vệt cọ chồng nhau, và kéo "Viền mềm" không phải
 * vẽ lại lưới.
 */
class LocalRaster(val w: Int, val h: Int, val rgba: ByteArray) {
    /** Đọc song tuyến kênh [c] tại (u, v), ngoài ảnh thì lấy mép (như `sampleLow` của shader). */
    fun sample(c: Int, u: Float, v: Float): Float {
        val x = (u * w - 0.5f).coerceIn(0f, (w - 1).toFloat())
        val y = (v * h - 0.5f).coerceIn(0f, (h - 1).toFloat())
        val x0 = x.toInt()
        val y0 = y.toInt()
        val x1 = min(x0 + 1, w - 1)
        val y1 = min(y0 + 1, h - 1)
        val tx = x - x0
        val ty = y - y0
        fun at(i: Int, j: Int) = (rgba[4 * (j * w + i) + c].toInt() and 0xFF) / 255f
        val top = at(x0, y0) + (at(x1, y0) - at(x0, y0)) * tx
        val bot = at(x0, y1) + (at(x1, y1) - at(x0, y1)) * tx
        return top + (bot - top) * ty
    }

    companion object {
        const val EDGE = 512
        private const val KEPT = 6
        private val cache = LinkedHashMap<Any, LocalRaster>(16, 0.75f, true)

        /** Lưới của các vùng tự vẽ trong [locals] cho ảnh [fullW] x [fullH]; null khi không có vùng tự vẽ nào. */
        fun of(locals: List<LocalMask>, fullW: Int, fullH: Int): LocalRaster? {
            val shapes = locals.take(LocalMath.MAX_LOCALS).map { if (it.kind == LocalKind.DRAWN) it.strokes else emptyList() }
            if (shapes.all { it.isEmpty() } || fullW <= 0 || fullH <= 0) return null
            val k = EDGE.toFloat() / max(fullW, fullH)
            val w = max(1, (fullW * k).roundToInt())
            val h = max(1, (fullH * k).roundToInt())
            val key = Triple(w, h, shapes)
            synchronized(cache) { cache[key] }?.let { return it }
            val rgba = ByteArray(4 * w * h)
            shapes.forEachIndexed { c, s -> if (s.isNotEmpty()) channel(s, w, h, rgba, c) }
            return LocalRaster(w, h, rgba).also { r ->
                synchronized(cache) {
                    cache[key] = r
                    while (cache.size > KEPT) cache.remove(cache.keys.first())
                }
            }
        }

        private fun channel(strokes: List<LocalStroke>, w: Int, h: Int, rgba: ByteArray, c: Int) {
            val on = BooleanArray(w * h)
            var soft = Float.MAX_VALUE
            for (s in strokes) {
                val p = s.points()
                for (i in p.indices) p[i] *= if (i % 2 == 0) w.toFloat() else h.toFloat()
                val r = max(s.r * max(w, h), 1f)
                if (s.mode != StrokeMode.ERASE) soft = min(soft, r)
                when (s.mode) {
                    StrokeMode.PAINT -> paint(on, w, h, p, r, true)
                    StrokeMode.ERASE -> paint(on, w, h, p, r, false)
                    StrokeMode.FILL -> fill(on, w, h, p)
                }
            }
            if (soft == Float.MAX_VALUE) return
            val d2 = inside(on, w, h)
            for (i in on.indices) {
                if (on[i]) rgba[4 * i + c] = (min(1f, sqrt(d2[i]) / soft) * 255f + 0.5f).toInt().toByte()
            }
        }

        /** Tô hoặc tẩy một chuỗi "viên thuốc" bán kính [r] dọc các điểm [p]. */
        private fun paint(on: BooleanArray, w: Int, h: Int, p: FloatArray, r: Float, value: Boolean) {
            val n = p.size / 2
            for (i in 0 until max(1, n - 1)) {
                val ax = p[2 * i]
                val ay = p[2 * i + 1]
                val j = min(i + 1, n - 1)
                val bx = p[2 * j]
                val by = p[2 * j + 1]
                // Đoạn dài cắt nhỏ để khung bao mỗi lần tô nhỏ.
                val parts = max(1, ceil(hypot(bx - ax, by - ay) / (2 * r)).toInt())
                for (k in 0 until parts) {
                    val t0 = k.toFloat() / parts
                    val t1 = (k + 1f) / parts
                    capsule(on, w, h, ax + (bx - ax) * t0, ay + (by - ay) * t0, ax + (bx - ax) * t1, ay + (by - ay) * t1, r, value)
                }
            }
        }

        private fun capsule(on: BooleanArray, w: Int, h: Int, ax: Float, ay: Float, bx: Float, by: Float, r: Float, value: Boolean) {
            val x0 = max(0, floor(min(ax, bx) - r).toInt())
            val x1 = min(w - 1, ceil(max(ax, bx) + r).toInt())
            val y0 = max(0, floor(min(ay, by) - r).toInt())
            val y1 = min(h - 1, ceil(max(ay, by) + r).toInt())
            val dx = bx - ax
            val dy = by - ay
            val len2 = dx * dx + dy * dy
            for (y in y0..y1) {
                val py = y + 0.5f
                for (x in x0..x1) {
                    val px = x + 0.5f
                    val t = if (len2 > 0f) (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0f, 1f) else 0f
                    val qx = px - (ax + dx * t)
                    val qy = py - (ay + dy * t)
                    if (qx * qx + qy * qy <= r * r) on[y * w + x] = value
                }
            }
        }

        /** Phần trong của vòng khép kín [p] (chỗ vòng tự cắt nhau vẫn tính là trong). */
        private fun fill(on: BooleanArray, w: Int, h: Int, p: FloatArray) {
            val n = p.size / 2
            if (n < 3) return
            val wind = IntArray(w + 1)
            for (y in 0 until h) {
                val py = y + 0.5f
                wind.fill(0)
                for (i in 0 until n) {
                    val j = (i + 1) % n
                    val y0 = p[2 * i + 1]
                    val y1 = p[2 * j + 1]
                    if ((y0 <= py) == (y1 <= py)) continue
                    val x = p[2 * i] + (py - y0) / (y1 - y0) * (p[2 * j] - p[2 * i])
                    wind[ceil(x - 0.5f).toInt().coerceIn(0, w)] += if (y1 > y0) 1 else -1
                }
                var sum = 0
                for (x in 0 until w) {
                    sum += wind[x]
                    if (sum != 0) on[y * w + x] = true
                }
            }
        }

        /**
         * Bình phương khoảng cách từ mỗi ô trong vùng tới ô ngoài vùng gần nhất (biến đổi khoảng cách Euclid hai lượt của
         * Felzenszwalb). Mép ảnh không tính là mép vùng, nên tô sát mép thì vẫn chỉnh đủ tới mép.
         */
        private fun inside(on: BooleanArray, w: Int, h: Int): FloatArray {
            val far = 1e12f
            val d = FloatArray(w * h) { if (on[it]) far else 0f }
            val n = max(w, h)
            val f = FloatArray(n)
            val out = FloatArray(n)
            val v = IntArray(n)
            val z = FloatArray(n + 1)
            fun pass(len: Int) {
                var k = 0
                v[0] = 0
                z[0] = -Float.MAX_VALUE
                z[1] = Float.MAX_VALUE
                for (q in 1 until len) {
                    var s: Float
                    while (true) {
                        val a = v[k]
                        s = if (f[q] >= far && f[a] >= far) Float.MAX_VALUE else ((f[q] + q * q) - (f[a] + a * a)) / (2f * (q - a))
                        if (s <= z[k] && k > 0) k-- else break
                    }
                    if (s <= z[k]) {
                        v[k] = q
                        z[k + 1] = Float.MAX_VALUE
                        continue
                    }
                    if (s == Float.MAX_VALUE) continue
                    k++
                    v[k] = q
                    z[k] = s
                    z[k + 1] = Float.MAX_VALUE
                }
                k = 0
                for (q in 0 until len) {
                    while (z[k + 1] < q) k++
                    val a = q - v[k]
                    out[q] = min(far, a * a + f[v[k]])
                }
            }
            for (x in 0 until w) {
                for (y in 0 until h) f[y] = d[y * w + x]
                pass(h)
                for (y in 0 until h) d[y * w + x] = out[y]
            }
            for (y in 0 until h) {
                for (x in 0 until w) f[x] = d[y * w + x]
                pass(w)
                for (x in 0 until w) d[y * w + x] = out[x]
            }
            return d
        }
    }
}

/** Các số shader cần cho một vùng, lấy từ đúng chỗ CPU đang dùng để hai bên không lệch nhau. */
object LocalUniforms {
    /** Ghi vùng thứ [i]: góc xoay vào [rot], (lục/hồng, phủ màu, cos, sin xoay sắc) vào [col], sắc màu phủ vào [tone]. */
    fun of(m: LocalMask, rot: FloatArray, col: FloatArray, tone: FloatArray, i: Int) {
        val p = m.pre
        rot[2 * i] = p.cosA
        rot[2 * i + 1] = p.sinA
        col[4 * i] = m.tint / 100f
        col[4 * i + 1] = m.color / 100f
        col[4 * i + 2] = if (m.hue == 0f) 1f else p.cosH
        col[4 * i + 3] = if (m.hue == 0f) 0f else p.sinH
        p.tone.copyInto(tone, 3 * i)
    }
}
