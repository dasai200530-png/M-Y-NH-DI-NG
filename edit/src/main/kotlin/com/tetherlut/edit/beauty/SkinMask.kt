package com.tetherlut.edit.beauty

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Mặt nạ cùng lưới (cạnh dài 512): [skin] 0..255 (da, trừ mắt/mày/môi); [faceId] 0 hoặc k+1 (k = chỉ số khuôn mặt,
 * trái→phải) = mặt có trọng số lớn nhất tại ô đó, [faceWeight] 0..255 = trọng số đó (viền mặt nới xuống cổ, làm
 * mềm); [person] 0..255 = người (mọi lớp khác nền, làm mềm nhẹ); [clothes] 0..255 = quần áo (lớp 4, box r2 một lượt).
 */
class SkinMasks(
    val w: Int,
    val h: Int,
    val skin: ByteArray,
    val faceId: ByteArray,
    val faceWeight: ByteArray,
    val person: ByteArray,
    val clothes: ByteArray = ByteArray(w * h),
    /** Trong viền môi (răng), làm mềm 1 ô. */
    val teeth: ByteArray = ByteArray(w * h),
    /** Trong viền mắt (lòng trắng, mống mắt), làm mềm 1 ô. */
    val eyes: ByteArray = ByteArray(w * h),
)

object SkinMask {
    const val LONG_EDGE = 512
    private const val ENLARGE = 1.15f
    private const val BLUR_RADIUS = 4
    private const val BLUR_PASSES = 2
    private const val CLOTHES_BLUR_RADIUS = 2
    private const val CLOTHES_CLASS = 4

    /** The face region reaches below the chin by this fraction of the nose-bridge (168) to chin (152) distance. */
    private const val NECK_EXTENSION = 0.6f

    /** Mask grid (w, h) of an image: long edge [LONG_EDGE], the short edge scaled and rounded (at least 1). */
    internal fun gridSize(imageW: Int, imageH: Int): Pair<Int, Int> {
        val scale = LONG_EDGE.toFloat() / max(imageW, imageH)
        val w = if (imageW >= imageH) LONG_EDGE else max(1, (imageW * scale).roundToInt())
        val h = if (imageH >= imageW) LONG_EDGE else max(1, (imageH * scale).roundToInt())
        return w to h
    }

    fun build(cat: CategoryMask, faces: List<FaceData>, imageW: Int, imageH: Int): SkinMasks {
        require(faces.size <= 255) { "too many faces" }
        val (w, h) = gridSize(imageW, imageH)

        // Nearest-neighbour resample onto the grid: classes 2 and 3 (skin), class 4 (clothes); person: PersonMask.
        val m = FloatArray(w * h)
        val cm = FloatArray(w * h)
        for (y in 0 until h) {
            val sy = min(cat.h - 1, ((y + 0.5f) * cat.h / h).toInt())
            for (x in 0 until w) {
                val sx = min(cat.w - 1, ((x + 0.5f) * cat.w / w).toInt())
                val c = cat.data[sy * cat.w + sx].toInt()
                m[y * w + x] = if (c == 2 || c == 3) 1f else 0f
                cm[y * w + x] = if (c == CLOTHES_CLASS) 1f else 0f
            }
        }

        val excl = FloatArray(w * h)
        val faceId = ByteArray(w * h)
        val best = FloatArray(w * h)
        val region = FloatArray(w * h)
        val teethF = FloatArray(w * h)
        val eyesF = FloatArray(w * h)
        faces.forEachIndexed { k, face ->
            fun pts(ids: IntArray) = ids.map { face.point(it, w, h) }
            // Per-face weight: oval extended down over the neck, feathered like the skin; the largest weight wins
            // (a later face on ties). Weights that round to 0 of 255 (incl. the running-sum blur's float residue)
            // do not count.
            region.fill(0f)
            fillPolygon(neckExtended(face, w, h), w, h) { region[it] = 1f }
            repeat(BLUR_PASSES) { boxBlur(region, w, h, BLUR_RADIUS) }
            for (i in region.indices) {
                if (region[i] * 255f >= 0.5f && region[i] >= best[i]) {
                    best[i] = region[i]
                    faceId[i] = (k + 1).toByte()
                }
            }
            val holes = listOf(
                pts(FaceMesh.RIGHT_EYE),
                pts(FaceMesh.LEFT_EYE),
                convexHull(pts(FaceMesh.RIGHT_BROW)),
                convexHull(pts(FaceMesh.LEFT_BROW)),
                pts(FaceMesh.LIPS_OUTER),
            )
            for (poly in holes) fillPolygon(enlarge(poly), w, h) { excl[it] = 1f }
            fillPolygon(pts(FaceMesh.LIPS_INNER), w, h) { teethF[it] = 1f }
            fillPolygon(pts(FaceMesh.RIGHT_EYE), w, h) { eyesF[it] = 1f }
            fillPolygon(pts(FaceMesh.LEFT_EYE), w, h) { eyesF[it] = 1f }
        }

        repeat(BLUR_PASSES) { boxBlur(m, w, h, BLUR_RADIUS) }
        boxBlur(excl, w, h, 1)
        val skin = ByteArray(w * h) { ((m[it] * (1f - excl[it])).coerceIn(0f, 1f) * 255f).roundToInt().toByte() }
        val faceWeight = ByteArray(w * h) { (best[it].coerceIn(0f, 1f) * 255f).roundToInt().toByte() }
        val person = PersonMask.from(cat, imageW, imageH).values
        boxBlur(cm, w, h, CLOTHES_BLUR_RADIUS)
        val clothes = ByteArray(w * h) { (cm[it].coerceIn(0f, 1f) * 255f).roundToInt().toByte() }
        boxBlur(teethF, w, h, 1)
        boxBlur(eyesF, w, h, 1)
        val teeth = ByteArray(w * h) { (teethF[it].coerceIn(0f, 1f) * 255f).roundToInt().toByte() }
        val eyes = ByteArray(w * h) { (eyesF[it].coerceIn(0f, 1f) * 255f).roundToInt().toByte() }
        return SkinMasks(w, h, skin, faceId, faceWeight, person, clothes, teeth, eyes)
    }

    /**
     * The face oval extended downward over the neck: convex hull of the oval and of the oval moved along the
     * nose-bridge (168) to chin (152) direction by [NECK_EXTENSION] of that distance. Grid pixels.
     */
    private fun neckExtended(face: FaceData, w: Int, h: Int): List<Vec2> {
        val oval = FaceMesh.OVAL.map { face.point(it, w, h) }
        val down = face.point(FaceMesh.CHIN, w, h) - face.point(FaceMesh.AXIS_TOP, w, h)
        if (down.length() < 1e-6f) return oval
        val shift = down * NECK_EXTENSION
        return convexHull(oval + oval.map { it + shift })
    }

    private fun enlarge(poly: List<Vec2>): List<Vec2> {
        if (poly.isEmpty()) return poly
        val cx = poly.sumOf { it.x.toDouble() }.toFloat() / poly.size
        val cy = poly.sumOf { it.y.toDouble() }.toFloat() / poly.size
        return poly.map { Vec2(cx + (it.x - cx) * ENLARGE, cy + (it.y - cy) * ENLARGE) }
    }

    /** Andrew's monotone chain. */
    private fun convexHull(points: List<Vec2>): List<Vec2> {
        val p = points.sortedWith(compareBy({ it.x }, { it.y }))
        if (p.size < 3) return p
        fun cross(o: Vec2, a: Vec2, b: Vec2) = (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)
        val hull = ArrayList<Vec2>()
        for (pt in p) {
            while (hull.size >= 2 && cross(hull[hull.size - 2], hull[hull.size - 1], pt) <= 0f) hull.removeAt(hull.size - 1)
            hull.add(pt)
        }
        val lower = hull.size + 1
        for (i in p.size - 2 downTo 0) {
            val pt = p[i]
            while (hull.size >= lower && cross(hull[hull.size - 2], hull[hull.size - 1], pt) <= 0f) hull.removeAt(hull.size - 1)
            hull.add(pt)
        }
        hull.removeAt(hull.size - 1)
        return hull
    }

    /** Even-odd scanline fill sampled at pixel centers (x+0.5, y+0.5). */
    private fun fillPolygon(poly: List<Vec2>, w: Int, h: Int, set: (Int) -> Unit) {
        if (poly.size < 3) return
        val minY = max(0, floor(poly.minOf { it.y } - 0.5f).toInt())
        val maxY = min(h - 1, ceil(poly.maxOf { it.y } - 0.5f).toInt())
        val xs = ArrayList<Float>()
        for (y in minY..maxY) {
            val cy = y + 0.5f
            xs.clear()
            for (i in poly.indices) {
                val a = poly[i]
                val b = poly[(i + 1) % poly.size]
                if ((a.y <= cy) != (b.y <= cy)) {
                    xs.add(a.x + (cy - a.y) / (b.y - a.y) * (b.x - a.x))
                }
            }
            xs.sort()
            var i = 0
            while (i + 1 < xs.size) {
                val x0 = max(0, ceil(xs[i] - 0.5f).toInt())
                val x1 = min(w - 1, ceil(xs[i + 1] - 0.5f).toInt() - 1)
                for (x in x0..x1) set(y * w + x)
                i += 2
            }
        }
    }

    /** In-place separable box blur, edge pixels replicated. */
    internal fun boxBlur(a: FloatArray, w: Int, h: Int, r: Int) {
        val n = 2 * r + 1
        val line = FloatArray(max(w, h))
        val out = FloatArray(max(w, h))
        for (y in 0 until h) {
            for (x in 0 until w) line[x] = a[y * w + x]
            blurLine(line, out, w, r, n)
            for (x in 0 until w) a[y * w + x] = out[x]
        }
        for (x in 0 until w) {
            for (y in 0 until h) line[y] = a[y * w + x]
            blurLine(line, out, h, r, n)
            for (y in 0 until h) a[y * w + x] = out[y]
        }
    }

    internal fun blurLine(src: FloatArray, dst: FloatArray, len: Int, r: Int, n: Int) {
        var sum = 0f
        for (i in -r..r) sum += src[i.coerceIn(0, len - 1)]
        for (i in 0 until len) {
            dst[i] = sum / n
            sum += src[(i + r + 1).coerceAtMost(len - 1)] - src[(i - r).coerceAtLeast(0)]
        }
    }
}
