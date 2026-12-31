package com.tetherlut.edit.beauty

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Xác suất "là da" 0..1 (da mặt cộng da cơ thể) trên lưới [w] × [h] phủ kín khung hình. */
class SkinProb(val w: Int, val h: Int, val values: FloatArray) {
    init {
        require(values.size.toLong() == w.toLong() * h) { "mask size mismatch" }
    }
}

/** Mặt nạ của một khung hình video và bán kính làm mịn hợp với cỡ mặt trong khung. */
class LiveSkin(val masks: SkinMasks, val radiusNorm: Float) {
    /** Các bước làm đẹp dùng được cho video: chỉ chỉnh da, răng, mắt; không bóp mặt hay dáng. */
    fun plan(p: EditParams) = BeautyPlan(
        ops = emptyList(),
        masks = masks,
        smoothAll = p[Adjust.SKIN_SMOOTH],
        whitenAll = p[Adjust.SKIN_WHITEN],
        smoothFace = FloatArray(0),
        whitenFace = FloatArray(0),
        radiusNorm = radiusNorm,
        teethAll = p[Adjust.TEETH_WHITEN],
        eyesAll = p[Adjust.EYE_BRIGHTEN],
        evenAll = p[Adjust.SKIN_EVEN],
    )

    companion object {
        val ADJUSTS = listOf(Adjust.SKIN_SMOOTH, Adjust.SKIN_EVEN, Adjust.SKIN_WHITEN, Adjust.TEETH_WHITEN, Adjust.EYE_BRIGHTEN)

        fun wanted(p: EditParams): Boolean = ADJUSTS.any { p[it] != 0f }
    }
}

/**
 * Giữ mặt nạ da ổn định qua các khung hình của video.
 *
 * Bộ tách da chậm nên chỉ chạy vài khung một lần và chỉ khoanh vùng thô ([skin]). Đường viền thật của từng khung lấy từ
 * chính màu của khung đó: điểm trong vùng mà giống màu da đo được trên mặt và trên người thì là da. Nhờ vậy viền theo kịp
 * tóc, tay đang cử động, không phải đợi bộ tách. Vị trí mặt, vùng và mặt nạ đều được làm trơn theo thời gian để không nhấp
 * nháy; đổi cảnh ([isCut]) thì gọi [reset]. Không an toàn đa luồng.
 */
class SkinTracker {
    /** Màu da đo được: sắc (r, g trên tổng) với độ tản, và độ sáng trung bình. */
    private class Tone(val r: Float, val g: Float, val sr: Float, val sg: Float, val y: Float) {
        fun toward(o: Tone, k: Float) =
            Tone(r + (o.r - r) * k, g + (o.g - g) * k, sr + (o.sr - sr) * k, sg + (o.sg - sg) * k, y + (o.y - y) * k)
    }

    private class Track(var face: FaceData) {
        var weight = 1f
        var found = true
        var tone: Tone? = null
    }

    private val tracks = ArrayList<Track>()
    private var target: SkinProb? = null
    private var gate: FloatArray? = null
    private var body: Tone? = null
    private var last: FloatArray? = null
    private var radius = 0f
    private var thumb: FloatArray? = null

    /** Có mặt vừa mất dấu: nên dò lại cả khung. */
    val lost: Boolean get() = tracks.any { !it.found }
    val faceCount: Int get() = tracks.size

    fun reset() {
        tracks.clear()
        target = null
        gate = null
        body = null
        last = null
        radius = 0f
    }

    /** Khung này khác hẳn khung trước (đổi cảnh, sang clip khác). Khung đầu tiên cũng tính là đổi cảnh. */
    fun isCut(argb: IntArray, w: Int, h: Int): Boolean {
        val now = FloatArray(THUMB * THUMB)
        for (y in 0 until THUMB) for (x in 0 until THUMB) {
            var s = 0
            for (j in 0..2) for (i in 0..2) {
                val px = ((x * 3 + i) * 2 + 1) * w / (THUMB * 6)
                val py = ((y * 3 + j) * 2 + 1) * h / (THUMB * 6)
                s += luma(argb[py * w + px])
            }
            now[y * THUMB + x] = s / (9f * 255f)
        }
        val before = thumb
        thumb = now
        if (before == null) return true
        var d = 0f
        for (i in now.indices) d += abs(now[i] - before[i])
        return d / now.size > CUT
    }

    /** Chỗ cần đo lại các mặt đang theo, điểm ảnh của khung [w] × [h]. */
    fun boxes(w: Int, h: Int): List<FaceBox> = tracks.map { FarFaces.boxOf(it.face, w, h) }

    /** Các mặt đo được ở khung này; mặt đang theo mà không thấy thì mờ dần rồi bỏ. */
    fun faces(found: List<FaceData>, w: Int, h: Int) {
        val fresh = tracks.isEmpty()
        val left = found.toMutableList()
        for (t in tracks) {
            val box = FarFaces.boxOf(t.face, w, h)
            val near = left.map { it to FarFaces.boxOf(it, w, h).covers(box) }.filter { it.second > SAME }.maxByOrNull { it.second }?.first
            t.found = near != null
            if (near == null) {
                t.weight -= FADE_OUT
                continue
            }
            left -= near
            t.weight = min(1f, t.weight + FADE_IN)
            t.face = steady(t.face, near, w, h)
        }
        tracks.removeAll { it.weight <= 0f }
        for (f in left) {
            val box = FarFaces.boxOf(f, w, h)
            if (tracks.any { FarFaces.boxOf(it.face, w, h).covers(box) > SAME }) continue
            tracks += Track(f).apply { if (!fresh) weight = FADE_IN }
        }
    }

    /** Đứng yên thì trung bình với khung trước (hết rung), đang chuyển động thì theo ngay (không bị tụt lại). */
    private fun steady(old: FaceData, now: FaceData, w: Int, h: Int): FaceData {
        var move = 0f
        for (i in FaceMesh.OVAL) move += (now.point(i, w, h) - old.point(i, w, h)).length()
        move /= FaceMesh.OVAL.size * max(1f, now.widthPx(w, h))
        val k = (STILL + move * FOLLOW).coerceAtMost(1f)
        return FaceData(FloatArray(now.landmarks.size) { old.landmarks[it] + (now.landmarks[it] - old.landmarks[it]) * k })
    }

    /** Kết quả bộ tách da, tính trên khung [argb] (có thể là vài khung trước). */
    fun skin(p: SkinProb, argb: IntArray, w: Int, h: Int) {
        // Màu da của người trong khung: chỉ lấy chỗ bộ tách chắc chắn.
        val seen = ArrayList<Int>()
        for (y in 0 until h step SAMPLE) {
            val sy = (y * p.h / h) * p.w
            for (x in 0 until w step SAMPLE) if (p.values[sy + x * p.w / w] > SURE) seen += argb[y * w + x]
        }
        toneOf(seen)?.let { t -> body = body?.toward(t, TONE_STEP) ?: t }
        // Nới vùng ra một chút: người còn di chuyển tới lần tách sau.
        val v = p.values.copyOf()
        SkinMask.boxBlur(v, p.w, p.h, GATE_REACH)
        for (i in v.indices) v[i] = smooth(GATE_LOW, GATE_HIGH, v[i])
        if (gate?.size != v.size) gate = v.copyOf()
        target = SkinProb(p.w, p.h, v)
    }

    /** Mặt nạ của khung [argb]; ngoài [area] (phần nền mờ hai bên clip) không có gì. */
    fun masks(argb: IntArray, w: Int, h: Int, area: CropRect = CropRect(0, 0, w, h)): LiveSkin {
        require(argb.size.toLong() == w.toLong() * h) { "image size mismatch" }
        val n = w * h
        val region = FloatArray(n)
        val goal = target
        val g = gate
        if (goal != null && g != null) {
            for (i in g.indices) g[i] += (goal.values[i] - g[i]) * GATE_STEP
            upsample(g, goal.w, goal.h, region, w, h)
        }
        val holes = FloatArray(n)
        val teeth = FloatArray(n)
        val eyes = FloatArray(n)
        val oval = FloatArray(n)
        val tones = ArrayList<Tone>()
        for (t in tracks) {
            fun pts(ids: IntArray) = ids.map { t.face.point(it, w, h) }
            fun fill(out: FloatArray, poly: List<Vec2>) = SkinMask.fillPolygon(poly, w, h) { out[it] = max(out[it], t.weight) }
            if (t.found) {
                val inside = ArrayList<Int>()
                SkinMask.fillPolygon(SkinMask.scaled(pts(FaceMesh.OVAL), FACE_CORE), w, h) { inside += argb[it] }
                toneOf(inside)?.let { now -> t.tone = t.tone?.toward(now, TONE_STEP) ?: now }
            }
            t.tone?.let { tones += it }
            fill(oval, pts(FaceMesh.OVAL))
            for (eye in listOf(FaceMesh.RIGHT_EYE, FaceMesh.LEFT_EYE)) {
                fill(eyes, pts(eye))
                fill(holes, SkinMask.scaled(pts(eye), HOLE))
            }
            for (brow in listOf(FaceMesh.RIGHT_BROW, FaceMesh.LEFT_BROW)) {
                fill(holes, SkinMask.scaled(SkinMask.convexHull(pts(brow)), HOLE))
            }
            fill(teeth, pts(FaceMesh.LIPS_INNER))
            fill(holes, SkinMask.scaled(pts(FaceMesh.LIPS_OUTER), HOLE))
        }
        body?.let { tones += it }
        if (tracks.isNotEmpty()) for (i in 0 until n) if (oval[i] > region[i]) region[i] = oval[i]

        val v = FloatArray(n)
        for (y in area.y until min(h, area.y + area.h)) for (x in area.x until min(w, area.x + area.w)) {
            val i = y * w + x
            if (region[i] > 0f) v[i] = region[i] * likeness(argb[i], tones)
        }
        SkinMask.boxBlur(v, w, h, SOFT)
        if (tracks.isNotEmpty()) for (a in listOf(holes, teeth, eyes)) SkinMask.boxBlur(a, w, h, 1)
        val before = last?.takeIf { it.size == n }
        for (i in 0 until n) {
            // Làm mềm xong thì nửa ngoài của viền đã lấn sang nền: kéo mức 0 vào trong để nền sát da không bị chỉnh.
            var s = ((v[i] - EDGE) / (1f - 2f * EDGE)).coerceIn(0f, 1f)
            s = s * (1f - holes[i].coerceIn(0f, 1f))
            if (before != null) s = before[i] + (s - before[i]) * min(1f, MASK_STEP + abs(s - before[i]))
            v[i] = s
        }
        last = v

        val widths = tracks.map { it.face.widthPx(w, h) / max(w, h) }.sorted()
        if (widths.isNotEmpty()) {
            val now = BeautyPlanner.RHO_FACE * widths[widths.size / 2]
            radius = if (radius == 0f) now else radius + (now - radius) * RADIUS_STEP
        }
        val none = ByteArray(n)
        return LiveSkin(
            SkinMasks(w, h, bytes(v), none, none, none, none, bytes(teeth), bytes(eyes), none),
            if (radius > 0f) radius else BeautyPlanner.RHO_NO_FACE,
        )
    }

    private fun bytes(a: FloatArray) = ByteArray(a.size) { (a[it].coerceIn(0f, 1f) * 255f).roundToInt().toByte() }

    /** Trung bình và độ tản của màu, tính lại một lượt sau khi bỏ các điểm lạc (tóc, kính, bóng loáng). */
    private fun toneOf(px: List<Int>): Tone? {
        var mr = 0f
        var mg = 0f
        var my = 0f
        var sr = 1f
        var sg = 1f
        repeat(2) { pass ->
            var c = 0
            var r1 = 0f
            var g1 = 0f
            var y1 = 0f
            var r2 = 0f
            var g2 = 0f
            for (p in px) {
                val r = p shr 16 and 255
                val g = p shr 8 and 255
                val sum = r + g + (p and 255)
                if (sum < DARK) continue
                val cr = r.toFloat() / sum
                val cg = g.toFloat() / sum
                val y = luma(p).toFloat()
                if (pass > 0 && (abs(cr - mr) > 2f * max(sr, SPREAD_MIN_R) || abs(cg - mg) > 2f * max(sg, SPREAD_MIN_G) || y < my * 0.5f)) continue
                c++
                r1 += cr
                g1 += cg
                y1 += y
                r2 += cr * cr
                g2 += cg * cg
            }
            if (c < MIN_SAMPLES) return null
            mr = r1 / c
            mg = g1 / c
            my = y1 / c
            sr = sqrt(max(0f, r2 / c - mr * mr))
            sg = sqrt(max(0f, g2 / c - mg * mg))
        }
        return Tone(mr, mg, sr.coerceIn(SPREAD_MIN_R, SPREAD_MAX), sg.coerceIn(SPREAD_MIN_G, SPREAD_MAX), my)
    }

    private fun likeness(p: Int, tones: List<Tone>): Float {
        val r = p shr 16 and 255
        val g = p shr 8 and 255
        val sum = r + g + (p and 255)
        if (sum < DARK) return 0f
        val cr = r.toFloat() / sum
        val cg = g.toFloat() / sum
        val y = luma(p).toFloat()
        var best = 0f
        for (t in tones) {
            val a = (cr - t.r) / t.sr
            val b = (cg - t.g) / t.sg
            val d = a * a + b * b
            if (d >= FAR * FAR) continue
            best = max(best, (1f - smooth(NEAR * NEAR, FAR * FAR, d)) * smooth(SHADE_LOW * t.y, SHADE_HIGH * t.y, y))
        }
        return best
    }

    private fun upsample(a: FloatArray, aw: Int, ah: Int, out: FloatArray, w: Int, h: Int) {
        val ix = IntArray(w)
        val fx = FloatArray(w)
        for (x in 0 until w) {
            val u = ((x + 0.5f) * aw / w - 0.5f).coerceIn(0f, aw - 1f)
            ix[x] = min(u.toInt(), aw - 2).coerceAtLeast(0)
            fx[x] = u - ix[x]
        }
        val right = if (aw > 1) 1 else 0
        for (y in 0 until h) {
            val t = ((y + 0.5f) * ah / h - 0.5f).coerceIn(0f, ah - 1f)
            val y0 = min(t.toInt(), ah - 2).coerceAtLeast(0)
            val fy = t - y0
            val r0 = y0 * aw
            val r1 = min(y0 + 1, ah - 1) * aw
            for (x in 0 until w) {
                val i = ix[x]
                val top = a[r0 + i] + (a[r0 + i + right] - a[r0 + i]) * fx[x]
                val low = a[r1 + i] + (a[r1 + i + right] - a[r1 + i]) * fx[x]
                out[y * w + x] = top + (low - top) * fy
            }
        }
    }

    private companion object {
        const val THUMB = 24
        const val CUT = 0.16f
        const val SAME = 0.3f
        const val FADE_IN = 0.2f
        const val FADE_OUT = 0.15f
        const val STILL = 0.35f
        const val FOLLOW = 25f

        const val SAMPLE = 3
        const val SURE = 0.85f
        const val TONE_STEP = 0.15f
        const val MIN_SAMPLES = 24
        const val DARK = 48
        const val SPREAD_MIN_R = 0.012f
        const val SPREAD_MIN_G = 0.008f
        const val SPREAD_MAX = 0.03f
        const val NEAR = 2.2f
        const val FAR = 3.8f
        const val SHADE_LOW = 0.25f
        const val SHADE_HIGH = 0.45f
        const val FACE_CORE = 0.75f
        const val HOLE = 1.15f

        const val GATE_REACH = 2
        const val GATE_LOW = 0.2f
        const val GATE_HIGH = 0.6f
        const val GATE_STEP = 0.35f
        const val SOFT = 2
        const val EDGE = 0.3f
        const val MASK_STEP = 0.45f
        const val RADIUS_STEP = 0.1f

        fun luma(p: Int): Int = (54 * (p shr 16 and 255) + 183 * (p shr 8 and 255) + 19 * (p and 255)) shr 8

        fun smooth(a: Float, b: Float, x: Float): Float {
            val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }
    }
}
