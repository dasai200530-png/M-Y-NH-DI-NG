package com.tetherlut.edit.beauty

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Mặt nạ cùng lưới (cạnh dài [SkinMask.LONG_EDGE]): [skin] 0..255 (da, trừ mắt/mày/môi); [faceId] 0 hoặc k+1 (k = chỉ số khuôn mặt,
 * trái→phải) = mặt có trọng số lớn nhất tại ô đó, [faceWeight] 0..255 = trọng số đó (viền mặt nới xuống cổ, làm
 * mềm); [person] 0..255 = người (mọi lớp khác nền, làm mềm nhẹ); [clothes] 0..255 = quần áo (lớp 4, làm mềm nhẹ).
 */
class SkinMasks(
    val w: Int,
    val h: Int,
    val skin: ByteArray,
    val faceId: ByteArray,
    val faceWeight: ByteArray,
    val person: ByteArray,
    val clothes: ByteArray = ByteArray(w * h),
    /** Trong viền môi (răng), làm mềm nhẹ. */
    val teeth: ByteArray = ByteArray(w * h),
    /** Trong viền mắt (lòng trắng, mống mắt), làm mềm nhẹ. */
    val eyes: ByteArray = ByteArray(w * h),
    /**
     * Hệ số dời của các phép bóp chỉ tác động lên người ([WarpOp.gated]): 255 trên người, giảm đều về 0 trong dải
     * [WarpMask.FALLOFF] bên ngoài. Dùng thẳng [person] thì nền sát người bị ép trong vài điểm ảnh, thành vệt nhòe.
     */
    val warp: ByteArray = person,
)

object SkinMask {
    const val LONG_EDGE = 1024
    private const val ENLARGE = 1.15f

    // Bán kính theo ô lưới 1024, bằng đúng bề rộng cũ (4, 2, 1 ô trên lưới 512): ranh giới da với tóc, áo vẫn là của model thô,
    // làm mềm hẹp hơn sẽ lộ viền chỉnh.
    private const val BLUR_RADIUS = 8
    private const val BLUR_PASSES = 2
    private const val CLOTHES_BLUR_RADIUS = 4
    private const val FEATURE_BLUR_RADIUS = 2
    private const val CLOTHES_CLASS = 4

    /** Sai số cộng dồn của phép làm mờ: hai trọng số lệch ít hơn mức này coi như bằng nhau. */
    private const val TIE = 1e-3f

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
        val teethF = FloatArray(w * h)
        val eyesF = FloatArray(w * h)
        faces.forEachIndexed { k, face ->
            fun pts(ids: IntArray) = ids.map { face.point(it, w, h) }
            // Per-face weight: oval extended down over the neck, feathered like the skin; the largest weight wins
            // (a later face on ties). Weights that round to 0 of 255 (incl. the running-sum blur's float residue)
            // do not count.
            // Only the polygon's box grown by the blur's reach is worked on: a face covers a small part of the grid.
            val poly = neckExtended(face, w, h)
            val pad = BLUR_PASSES * BLUR_RADIUS + 2
            val x0 = (floor(poly.minOf { it.x }).toInt() - pad).coerceIn(0, w - 1)
            val y0 = (floor(poly.minOf { it.y }).toInt() - pad).coerceIn(0, h - 1)
            val rw = (ceil(poly.maxOf { it.x }).toInt() + pad).coerceIn(x0, w - 1) - x0 + 1
            val rh = (ceil(poly.maxOf { it.y }).toInt() + pad).coerceIn(y0, h - 1) - y0 + 1
            val region = FloatArray(rw * rh)
            fillPolygon(poly, w, h) { region[(it / w - y0) * rw + it % w - x0] = 1f }
            repeat(BLUR_PASSES) { boxBlur(region, rw, rh, BLUR_RADIUS) }
            for (j in region.indices) {
                val i = (y0 + j / rw) * w + x0 + j % rw
                if (region[j] * 255f >= 0.5f && region[j] + TIE >= best[i]) {
                    best[i] = region[j]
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
            for (poly in holes) fillPolygon(scaled(poly, ENLARGE), w, h) { excl[it] = 1f }
            fillPolygon(pts(FaceMesh.LIPS_INNER), w, h) { teethF[it] = 1f }
            fillPolygon(pts(FaceMesh.RIGHT_EYE), w, h) { eyesF[it] = 1f }
            fillPolygon(pts(FaceMesh.LEFT_EYE), w, h) { eyesF[it] = 1f }
        }

        repeat(BLUR_PASSES) { boxBlur(m, w, h, BLUR_RADIUS) }
        boxBlur(excl, w, h, FEATURE_BLUR_RADIUS)
        val person = PersonMask.from(cat, imageW, imageH).values
        // Chặn theo mặt nạ người (mép đã bám ảnh): làm mịn, trắng da không loang ra nền sát mặt.
        val skin = ByteArray(w * h) {
            val v = ((m[it] * (1f - excl[it])).coerceIn(0f, 1f) * 255f).roundToInt()
            min(v, person[it].toInt() and 0xFF).toByte()
        }
        val faceWeight = ByteArray(w * h) { (best[it].coerceIn(0f, 1f) * 255f).roundToInt().toByte() }
        boxBlur(cm, w, h, CLOTHES_BLUR_RADIUS)
        val clothes = ByteArray(w * h) { (cm[it].coerceIn(0f, 1f) * 255f).roundToInt().toByte() }
        boxBlur(teethF, w, h, FEATURE_BLUR_RADIUS)
        boxBlur(eyesF, w, h, FEATURE_BLUR_RADIUS)
        val teeth = ByteArray(w * h) { (teethF[it].coerceIn(0f, 1f) * 255f).roundToInt().toByte() }
        val eyes = ByteArray(w * h) { (eyesF[it].coerceIn(0f, 1f) * 255f).roundToInt().toByte() }
        return SkinMasks(w, h, skin, faceId, faceWeight, person, clothes, teeth, eyes, WarpMask.from(person, w, h))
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

    /** Phóng đa giác quanh trung bình các đỉnh. */
    internal fun scaled(poly: List<Vec2>, k: Float): List<Vec2> {
        if (poly.isEmpty()) return poly
        val cx = poly.sumOf { it.x.toDouble() }.toFloat() / poly.size
        val cy = poly.sumOf { it.y.toDouble() }.toFloat() / poly.size
        return poly.map { Vec2(cx + (it.x - cx) * k, cy + (it.y - cy) * k) }
    }

    /** Andrew's monotone chain. */
    internal fun convexHull(points: List<Vec2>): List<Vec2> {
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
    internal fun fillPolygon(poly: List<Vec2>, w: Int, h: Int, set: (Int) -> Unit) {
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

    /**
     * In-place separable box blur, edge pixels replicated. The vertical pass keeps one running sum per column and walks
     * the rows, so memory is read in order (column by column was several times slower on the 1024 grid).
     */
    internal fun boxBlur(a: FloatArray, w: Int, h: Int, r: Int) {
        val n = 2 * r + 1
        val line = FloatArray(w)
        val out = FloatArray(w)
        val tmp = FloatArray(w * h)
        for (y in 0 until h) {
            System.arraycopy(a, y * w, line, 0, w)
            blurLine(line, out, w, r, n)
            System.arraycopy(out, 0, tmp, y * w, w)
        }
        val sum = FloatArray(w)
        for (i in -r..r) {
            val o = i.coerceIn(0, h - 1) * w
            for (x in 0 until w) sum[x] += tmp[o + x]
        }
        for (y in 0 until h) {
            val o = y * w
            val add = min(y + r + 1, h - 1) * w
            val sub = max(y - r, 0) * w
            for (x in 0 until w) {
                a[o + x] = sum[x] / n
                sum[x] += tmp[add + x] - tmp[sub + x]
            }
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
