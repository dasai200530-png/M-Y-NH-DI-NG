package com.tetherlut.edit.beauty

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Một mảnh cắt nằm trọn trong ảnh, theo điểm ảnh. */
data class CropRect(val x: Int, val y: Int, val w: Int, val h: Int)

/**
 * Tìm người đứng xa: khuôn mặt chỉ vài phần trăm khung hình thì các mô hình của MediaPipe (thu cả ảnh về 200-256 px)
 * không thấy. Ở đây là phần tính toán: chia ảnh thành ô để dò, chọn mặt đáng giữ, cắt quanh mặt và quanh người để các
 * mô hình nhìn thấy họ ở cỡ lớn, rồi đưa kết quả về tọa độ cả ảnh.
 */
object FarFaces {
    /** Mặt cao từ mức này (so với cạnh dài) đã thấy được khi dò cả ảnh: không cần dò từng ô nữa. */
    const val CLEAR_SHARE = 0.06f

    /** Mặt nhỏ hơn phần này của mặt lớn nhất là người qua đường phía sau: không làm đẹp. */
    const val MIN_OF_LARGEST = 0.25f

    private const val TILES_ALONG = 3
    private const val TILE_SHARE = 0.4f
    private const val MIN_TILED_EDGE = 960
    private const val SAME_FACE = 0.5f
    private const val FACE_CROP = 2.2f
    private const val PERSON_CROP = 9f
    private const val ABOVE_FACE = 1.5f
    private const val MAX_PERSON_SHARE = 0.6f

    /** Bỏ các khung trùng nhau, giữ khung chắc nhất. */
    fun unique(boxes: List<FaceBox>): List<FaceBox> {
        val kept = ArrayList<FaceBox>()
        for (b in boxes.sortedByDescending { it.score }) if (kept.none { it.covers(b) > SAME_FACE }) kept += b
        return kept
    }

    /** Mọi mặt đã thấy đều nhỏ (hoặc chưa thấy mặt nào): dò tiếp từng ô ở độ phân giải cao. */
    fun needsTiles(found: List<FaceBox>, w: Int, h: Int): Boolean = found.none { it.size >= CLEAR_SHARE * max(w, h) }

    /** Các ô vuông chồng nhau phủ kín ảnh; rỗng khi ảnh quá nhỏ để chia. */
    fun tiles(w: Int, h: Int): List<CropRect> {
        val long = max(w, h)
        if (long < MIN_TILED_EDGE) return emptyList()
        val side = (long * TILE_SHARE).roundToInt()
        fun starts(edge: Int): List<Int> {
            if (edge <= side) return listOf(0)
            // Bước đi tối đa bằng bước của cạnh dài, để chỗ chồng luôn rộng hơn một khuôn mặt nhỏ.
            val step = (1f - TILE_SHARE) * long / (TILES_ALONG - 1)
            val n = ceil((edge - side) / step - 1e-3f).toInt() + 1
            return List(n) { ((edge - side).toLong() * it / (n - 1)).toInt() }
        }
        return starts(h).flatMap { y -> starts(w).map { x -> CropRect(x, y, min(side, w - x), min(side, h - y)) } }
    }

    /**
     * Trong các khung [found], những mặt cần đo thêm: chưa có trong [known], không quá nhỏ so với mặt lớn nhất, lớn trước,
     * tổng cộng với [known] không quá [limit].
     */
    fun pick(found: List<FaceBox>, known: List<FaceBox>, limit: Int): List<FaceBox> {
        val largest = (found + known).maxOfOrNull { it.size } ?: return emptyList()
        return unique(found)
            .filter { b -> b.size >= MIN_OF_LARGEST * largest && known.none { it.covers(b) > SAME_FACE } }
            .sortedByDescending { it.size }
            .take(max(0, limit - known.size))
    }

    /** Vùng quanh mặt [box] để đo 478 điểm. */
    fun faceCrop(box: FaceBox, w: Int, h: Int): CropRect {
        val half = box.size * FACE_CROP / 2f
        val cx = box.x + box.w / 2f
        val cy = box.y + box.h / 2f
        return clipped(cx - half, cy - half, cx + half, cy + half, w, h)
    }

    /** Vùng chứa trọn người có mặt [box]; null khi vùng đó đã gần bằng cả ảnh (cắt ra không rõ hơn). */
    fun personCrop(box: FaceBox, w: Int, h: Int): CropRect? {
        val side = box.size * PERSON_CROP
        val cx = box.x + box.w / 2f
        val top = box.y - box.size * ABOVE_FACE
        val r = clipped(cx - side / 2f, top, cx + side / 2f, top + side, w, h)
        return r.takeIf { it.w.toFloat() * it.h < MAX_PERSON_SHARE * w * h }
    }

    private fun clipped(l: Float, t: Float, r: Float, b: Float, w: Int, h: Int): CropRect {
        val x0 = l.toInt().coerceIn(0, w - 1)
        val y0 = t.toInt().coerceIn(0, h - 1)
        return CropRect(x0, y0, ceil(r).toInt().coerceIn(x0 + 1, w) - x0, ceil(b).toInt().coerceIn(y0 + 1, h) - y0)
    }

    /** Khung bao đường viền mặt, theo điểm ảnh của ảnh [w] × [h]. */
    fun boxOf(face: FaceData, w: Int, h: Int): FaceBox {
        val xs = FaceMesh.OVAL.map { face.landmarks[2 * it] * w }
        val ys = FaceMesh.OVAL.map { face.landmarks[2 * it + 1] * h }
        return FaceBox(xs.min(), ys.min(), xs.max() - xs.min(), ys.max() - ys.min())
    }

    /** Mặt đo trong mảnh [crop] (tọa độ 0..1 của mảnh) đưa về tọa độ 0..1 của cả ảnh. */
    fun toImage(face: FaceData, crop: CropRect, w: Int, h: Int) = FaceData(moved(face.landmarks, 2, crop, w, h))

    fun toImage(body: BodyData, crop: CropRect, w: Int, h: Int) = BodyData(moved(body.landmarks, 3, crop, w, h))

    private fun moved(a: FloatArray, stride: Int, c: CropRect, w: Int, h: Int): FloatArray {
        val out = a.copyOf()
        for (i in out.indices step stride) {
            out[i] = (c.x + a[i] * c.w) / w
            out[i + 1] = (c.y + a[i + 1] * c.h) / h
        }
        return out
    }

    /** Trong các mặt đo được ở một mảnh, lấy đúng mặt của khung [box] (mảnh có thể dính cả người bên cạnh). */
    fun bestMatch(faces: List<FaceData>, box: FaceBox, w: Int, h: Int): FaceData? =
        faces.map { it to boxOf(it, w, h).covers(box) }.filter { it.second > SAME_FACE }.maxByOrNull { it.second }?.first

    /** Dáng [body] là của người có mặt [box]: mũi nằm trong (hoặc sát) khung mặt. */
    fun belongs(body: BodyData, box: FaceBox, w: Int, h: Int): Boolean {
        val nose = body.point(0, w, h)
        return nose.x in box.x - box.w / 2..box.x + box.w * 1.5f && nose.y in box.y - box.h / 2..box.y + box.h * 1.5f
    }

    /** Mặt nạ lớp của một mảnh; [center] là hoành độ người được cắt, trong khoảng [reach] quanh đó mảnh thay hẳn bản cũ. */
    class MaskPatch(val crop: CropRect, val mask: CategoryMask, val center: Float, val reach: Float)

    fun maskPatch(box: FaceBox, crop: CropRect, mask: CategoryMask) =
        MaskPatch(crop, mask, box.x + box.w / 2f, box.size * PERSON_CROP / 3f)

    /**
     * Dán mặt nạ các mảnh (tách từ ảnh phóng to nên nét hơn) lên mặt nạ cả ảnh [w] × [h]. Ra ngoài [MaskPatch.reach] chỉ thêm
     * người chứ không xóa: ở đó mảnh có thể chỉ thấy một phần của người khác.
     */
    fun patched(base: CategoryMask, w: Int, h: Int, patches: List<MaskPatch>): CategoryMask {
        if (patches.isEmpty()) return base
        val scale = min(1f, MaskRefine.MAX_EDGE.toFloat() / max(w, h))
        val gw = max(base.w, (w * scale).roundToInt())
        val gh = max(base.h, (h * scale).roundToInt())
        val out = ByteArray(gw * gh) {
            val sx = ((it % gw + 0.5f) * base.w / gw).toInt().coerceAtMost(base.w - 1)
            val sy = ((it / gw + 0.5f) * base.h / gh).toInt().coerceAtMost(base.h - 1)
            base.data[sy * base.w + sx]
        }
        for (p in patches) for (y in 0 until gh) {
            val v = ((y + 0.5f) * h / gh - p.crop.y) / p.crop.h
            if (v < 0f || v >= 1f) continue
            val sy = (v * p.mask.h).toInt()
            for (x in 0 until gw) {
                val px = (x + 0.5f) * w / gw
                val u = (px - p.crop.x) / p.crop.w
                if (u < 0f || u >= 1f) continue
                val c = p.mask.data[sy * p.mask.w + (u * p.mask.w).toInt()]
                if (c.toInt() != 0 || px in p.center - p.reach..p.center + p.reach) out[y * gw + x] = c
            }
        }
        return CategoryMask(gw, gh, out)
    }
}
