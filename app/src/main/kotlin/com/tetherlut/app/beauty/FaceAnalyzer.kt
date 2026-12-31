package com.tetherlut.app.beauty

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.ByteBufferExtractor
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.tetherlut.app.media.ImageLoader
import com.tetherlut.edit.beauty.BodyData
import com.tetherlut.edit.beauty.CategoryMask
import com.tetherlut.edit.beauty.CropRect
import com.tetherlut.edit.beauty.FaceBox
import com.tetherlut.edit.beauty.FaceData
import com.tetherlut.edit.beauty.FaceMesh
import com.tetherlut.edit.beauty.FarFaces
import com.tetherlut.edit.beauty.MaskRefine
import com.tetherlut.edit.beauty.PhotoAnalysis
import com.tetherlut.edit.beauty.PoseMesh
import com.tetherlut.edit.beauty.sortedLeftToRight
import java.io.Closeable
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/**
 * Phân tích ảnh trên máy bằng MediaPipe: Face Landmarker (478 điểm, tối đa 6 mặt) và bộ tách nhiều lớp
 * (0 nền, 1 tóc, 2 da cơ thể, 3 da mặt, 4 quần áo, 5 khác). Mô hình đọc từ `assets/models/`.
 * Người đứng xa ([FarFaces]) được [SmallFaceDetector] tìm ra rồi cắt riêng cho các mô hình trên.
 * Mọi lời gọi MediaPipe chạy trên một luồng riêng; mô hình nạp lười ở lần phân tích đầu
 * (lỗi nạp sẽ thử lại ở lần sau).
 */
class FaceAnalyzer(context: Context, private val log: (String) -> Unit) : Analyzer, Closeable {
    private val appContext = context.applicationContext
    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "mediapipe").apply { isDaemon = true } }
    private val mediapipe = executor.asCoroutineDispatcher()

    // Chỉ truy cập trên luồng [mediapipe].
    private var landmarker: FaceLandmarker? = null
    private var segmenter: ImageSegmenter? = null
    private var poseLandmarker: PoseLandmarker? = null
    private val smallFaces = SmallFaceDetector(appContext, log)
    private var closed = false

    override suspend fun analyze(original: File): Pair<PhotoAnalysis, CategoryMask> {
        val bitmap = withContext(Dispatchers.IO) { ImageLoader.decodeSampled(original, MAX_LONG_EDGE) }
        return try {
            withContext(mediapipe) {
                check(!closed) { "FaceAnalyzer đã đóng" }
                val image = BitmapImageBuilder(bitmap).build()
                try {
                    val near = detectFaces(image)
                    val nearMask = refined(segment(image), bitmap)
                    val nearBodies = detectBodies(image)   // null = lỗi pose (không phải "0 người")
                    val far = findFar(original, bitmap, near, nearBodies)
                    val faces = (near + far?.faces.orEmpty()).sortedLeftToRight()
                    val bodies = nearBodies?.plus(far?.bodies.orEmpty())?.sortedLeftToRight()
                    val mask = far?.patch(nearMask) ?: nearMask
                    val analysis = PhotoAnalysis(
                        version = if (bodies == null || far == null) 1 else PhotoAnalysis.CURRENT_VERSION,   // I4: lỗi pose hoặc lỗi tìm người xa thì lưu v1 để lần sau thử lại
                        imageW = bitmap.width,
                        imageH = bitmap.height,
                        faces = faces,
                        maskW = mask.w,
                        maskH = mask.h,
                        bodies = bodies ?: emptyList(),
                    )
                    analysis to mask
                } finally {
                    image.close()
                }
            }
        } finally {
            bitmap.recycle()
        }
    }

    /** Những người bộ dò chính bỏ sót vì quá nhỏ trong khung hình. */
    private class Far(
        val faces: List<FaceData>,
        val bodies: List<BodyData>,
        private val patches: List<FarFaces.MaskPatch>,
        private val w: Int,
        private val h: Int,
    ) {
        fun patch(mask: CategoryMask) = FarFaces.patched(mask, w, h, patches)
    }

    /** Lỗi (thiếu bộ nhớ, không nạp được mô hình…) thì ghi log và trả null; phần đã phân tích vẫn dùng được. */
    private fun findFar(original: File, whole: Bitmap, near: List<FaceData>, nearBodies: List<BodyData>?): Far? {
        val started = System.nanoTime()
        var large: Bitmap? = null
        return try {
            val seen = smallFaces.detect(whole)
            var w = whole.width
            var h = whole.height
            var found = seen
            val tiled = FarFaces.needsTiles(seen + near.map { FarFaces.boxOf(it, w, h) }, w, h)
            if (tiled || FarFaces.pick(seen, near.map { FarFaces.boxOf(it, w, h) }, MAX_FACES).isNotEmpty()) {
                val big = ImageLoader.decodeSampled(original, FAR_LONG_EDGE).also { large = it }
                val k = big.width.toFloat() / w
                w = big.width
                h = big.height
                found = seen.map { FaceBox(it.x * k, it.y * k, it.w * k, it.h * k, it.score) }
                if (tiled) found = found + FarFaces.tiles(w, h).flatMap { smallFaces.detect(big, it) }
            }
            val picked = FarFaces.pick(found, near.map { FarFaces.boxOf(it, w, h) }, MAX_FACES)
            val faces = ArrayList<FaceData>()
            val bodies = ArrayList<BodyData>()
            val patches = ArrayList<FarFaces.MaskPatch>()
            for (box in picked) {
                val source = large ?: break
                val crop = FarFaces.faceCrop(box, w, h)
                val measured = onCrop(source, crop, FACE_CROP_EDGE) { detectFaces(it) }.map { FarFaces.toImage(it, crop, w, h) }
                val face = FarFaces.bestMatch(measured, box, w, h) ?: continue
                if (faces.any { FarFaces.boxOf(it, w, h).covers(FarFaces.boxOf(face, w, h)) > 0.5f }) continue
                faces += face
                val around = FarFaces.personCrop(box, w, h) ?: continue
                onCrop(source, around, PERSON_CROP_EDGE) { image ->
                    patches += FarFaces.maskPatch(box, around, segment(image))
                    val body = detectBodies(image).orEmpty().map { FarFaces.toImage(it, around, w, h) }
                        .firstOrNull { FarFaces.belongs(it, box, w, h) }
                    if (body != null && nearBodies.orEmpty().none { FarFaces.belongs(it, box, w, h) }) bodies += body
                }
            }
            if (picked.isNotEmpty() || tiled) {
                log("Tìm người đứng xa: ${found.size} khung, thêm ${faces.size} mặt, ${(System.nanoTime() - started) / 1_000_000} ms")
            }
            Far(faces, bodies, patches, w, h)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            log("Không tìm được người đứng xa: $t")
            null
        } finally {
            large?.recycle()
        }
    }

    /** Cắt [crop] khỏi [source], phóng cho cạnh dài ít nhất [minEdge] rồi đưa cho [use]. */
    private fun <T> onCrop(source: Bitmap, crop: CropRect, minEdge: Int, use: (MPImage) -> T): T {
        val k = maxOf(1f, minEdge.toFloat() / maxOf(crop.w, crop.h))
        val cut = Bitmap.createBitmap(source, crop.x, crop.y, crop.w, crop.h, Matrix().apply { setScale(k, k) }, true)
        val image = BitmapImageBuilder(if (cut === source) source.copy(Bitmap.Config.ARGB_8888, false) else cut).build()
        return try {
            use(image)
        } finally {
            image.close()
        }
    }

    private fun detectFaces(image: MPImage): List<FaceData> {
        val lm = landmarker ?: createLandmarker().also { landmarker = it }
        val result = lm.detect(image)
        val faces = ArrayList<FaceData>()
        result.faceLandmarks().forEachIndexed { i, points ->
            if (points.size < FaceMesh.COUNT) {
                log("Bỏ qua khuôn mặt $i: chỉ có ${points.size}/${FaceMesh.COUNT} điểm")
                return@forEachIndexed
            }
            val xy = FloatArray(FaceMesh.COUNT * 2)
            for (k in 0 until FaceMesh.COUNT) {
                xy[2 * k] = points[k].x()
                xy[2 * k + 1] = points[k].y()
            }
            faces += FaceData(xy)
        }
        return faces.sortedLeftToRight()
    }

    /** Lỗi ở đây chỉ ghi log và trả null (phân tích v1, thử lại sau): phân tích khuôn mặt vẫn phải thành công. */
    private fun detectBodies(image: MPImage): List<BodyData>? {
        try {
            val pl = poseLandmarker ?: createPoseLandmarker().also { poseLandmarker = it }
            val bodies = ArrayList<BodyData>()
            pl.detect(image).landmarks().forEachIndexed { i, points ->
                if (points.size < PoseMesh.COUNT) {
                    log("Bỏ qua dáng người $i: chỉ có ${points.size}/${PoseMesh.COUNT} điểm")
                    return@forEachIndexed
                }
                val data = FloatArray(PoseMesh.COUNT * 3)
                for (k in 0 until PoseMesh.COUNT) {
                    val p = points[k]
                    data[3 * k] = p.x()
                    data[3 * k + 1] = p.y()
                    data[3 * k + 2] = p.visibility().orElse(0f)
                }
                bodies += BodyData(data)
            }
            return bodies.sortedLeftToRight()
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            log("Không phân tích được dáng người, bỏ qua: $t")
            return null
        }
    }

    private fun segment(image: MPImage): CategoryMask {
        val seg = segmenter ?: createSegmenter().also { segmenter = it }
        val result = seg.segment(image)
        result.confidenceMasks().ifPresent { masks -> masks.forEach { it.close() } }
        val maskImage = result.categoryMask().orElseThrow { IllegalStateException("bộ tách không trả mặt nạ lớp") }
        try {
            val w = maskImage.width
            val h = maskImage.height
            val buf = ByteBufferExtractor.extract(maskImage).duplicate()
            buf.rewind()
            require(buf.remaining().toLong() >= w.toLong() * h) { "mặt nạ ${w}x$h chỉ có ${buf.remaining()} byte" }
            val data = ByteArray(w * h)
            buf.get(data)
            return CategoryMask(w, h, data)
        } finally {
            maskImage.close()
        }
    }

    /** Kéo viền người về đúng mép trong ảnh; lỗi (hết bộ nhớ…) thì dùng mặt nạ thô như trước. */
    private fun refined(mask: CategoryMask, bitmap: Bitmap): CategoryMask = try {
        val started = System.nanoTime()
        val px = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(px, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        MaskRefine.refine(mask, px, bitmap.width, bitmap.height).also {
            log("Chỉnh viền mặt nạ ${mask.w}x${mask.h} -> ${it.w}x${it.h}, ${(System.nanoTime() - started) / 1_000_000} ms")
        }
    } catch (t: Throwable) {
        log("Không chỉnh được viền mặt nạ, dùng bản thô: ${t.javaClass.simpleName}")
        mask
    }

    private fun createLandmarker(): FaceLandmarker {
        val options = FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath(FACE_MODEL).build())
            .setRunningMode(RunningMode.IMAGE)
            .setNumFaces(MAX_FACES)
            .setMinFaceDetectionConfidence(MIN_FACE_CONFIDENCE)
            .build()
        return FaceLandmarker.createFromOptions(appContext, options).also { log("MediaPipe: nạp $FACE_MODEL") }
    }

    private fun createPoseLandmarker(): PoseLandmarker {
        val options = PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath(POSE_MODEL).build())
            .setRunningMode(RunningMode.IMAGE)
            .setNumPoses(MAX_POSES)
            .setMinPoseDetectionConfidence(MIN_POSE_CONFIDENCE)
            .build()
        return PoseLandmarker.createFromOptions(appContext, options).also { log("MediaPipe: nạp $POSE_MODEL") }
    }

    private fun createSegmenter(): ImageSegmenter {
        val options = ImageSegmenter.ImageSegmenterOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath(SEGMENT_MODEL).build())
            .setRunningMode(RunningMode.IMAGE)
            .setOutputCategoryMask(true)
            .setOutputConfidenceMasks(false)
            .build()
        return ImageSegmenter.createFromOptions(appContext, options).also { log("MediaPipe: nạp $SEGMENT_MODEL") }
    }

    override fun close() {
        runBlocking(mediapipe) {
            closed = true
            landmarker?.close()
            segmenter?.close()
            poseLandmarker?.close()
            smallFaces.close()
            landmarker = null
            segmenter = null
            poseLandmarker = null
        }
        executor.shutdown()
    }

    private companion object {
        const val MAX_LONG_EDGE = 1280

        /** Cạnh dài tối thiểu của ảnh để dò và cắt người đứng xa. */
        const val FAR_LONG_EDGE = 2560
        const val FACE_CROP_EDGE = 512
        const val PERSON_CROP_EDGE = 512
        const val MAX_FACES = 6
        const val MIN_FACE_CONFIDENCE = 0.5f
        const val MAX_POSES = 6
        const val MIN_POSE_CONFIDENCE = 0.5f
        const val POSE_MODEL = "models/pose_landmarker_full.task"
        const val FACE_MODEL = "models/face_landmarker.task"
        const val SEGMENT_MODEL = "models/selfie_multiclass_256x256.tflite"
    }
}
