package com.tetherlut.app.beauty

import android.content.Context
import android.graphics.Bitmap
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
import com.tetherlut.edit.beauty.FaceData
import com.tetherlut.edit.beauty.FaceMesh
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
    private var closed = false

    override suspend fun analyze(original: File): Pair<PhotoAnalysis, CategoryMask> {
        val bitmap = withContext(Dispatchers.IO) { ImageLoader.decodeSampled(original, MAX_LONG_EDGE) }
        return try {
            withContext(mediapipe) {
                check(!closed) { "FaceAnalyzer đã đóng" }
                val image = BitmapImageBuilder(bitmap).build()
                try {
                    val faces = detectFaces(image)
                    val mask = refined(segment(image), bitmap)
                    val bodies = detectBodies(image)   // null = lỗi pose (không phải "0 người")
                    val analysis = PhotoAnalysis(
                        version = if (bodies == null) 1 else PhotoAnalysis.CURRENT_VERSION,   // I4: lỗi pose lưu v1 để lần sau thử lại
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
            landmarker = null
            segmenter = null
            poseLandmarker = null
        }
        executor.shutdown()
    }

    private companion object {
        const val MAX_LONG_EDGE = 1280
        const val MAX_FACES = 6
        const val MIN_FACE_CONFIDENCE = 0.5f
        const val MAX_POSES = 6
        const val MIN_POSE_CONFIDENCE = 0.5f
        const val POSE_MODEL = "models/pose_landmarker_full.task"
        const val FACE_MODEL = "models/face_landmarker.task"
        const val SEGMENT_MODEL = "models/selfie_multiclass_256x256.tflite"
    }
}
