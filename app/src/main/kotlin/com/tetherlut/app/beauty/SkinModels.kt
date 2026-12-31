package com.tetherlut.app.beauty

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.ByteBufferExtractor
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter
import com.tetherlut.edit.beauty.FaceBox
import com.tetherlut.edit.beauty.FaceData
import com.tetherlut.edit.beauty.FaceMesh
import com.tetherlut.edit.beauty.FarFaces
import com.tetherlut.edit.beauty.SkinProb
import java.nio.ByteOrder

/** Các mô hình nhận dạng cho video, mỗi lời gọi một khung hình nhỏ (cạnh dài vài trăm điểm ảnh). An toàn đa luồng. */
interface SkinModels {
    /** Nạp hết mô hình; ném lỗi khi máy không chạy được. */
    fun warm()

    /** Dò mặt trong cả khung. */
    fun boxes(frame: Bitmap): List<FaceBox>

    /** 478 điểm của mặt ở quanh [near] (điểm ảnh của [frame]); null khi không thấy. */
    fun face(frame: Bitmap, near: FaceBox): FaceData?

    /** Xác suất da của khung đã ép về [SKIN_SIDE] × [SKIN_SIDE]. */
    fun skin(square: Bitmap): SkinProb

    /** Trả bộ nhớ của các mô hình; lần dùng sau tự nạp lại. */
    fun release()

    companion object {
        /** Cỡ đầu vào của bộ tách. Mô hình vốn ép cả khung về hình vuông này nên ép sẵn cho đỡ tốn. */
        const val SKIN_SIDE = 256
    }
}

/** Bản chạy bằng MediaPipe và YuNet. Mỗi mô hình một khóa riêng để tách da chạy song song với đo mặt được. */
class MediaPipeSkinModels(context: Context, private val log: (String) -> Unit) : SkinModels {
    private val appContext = context.applicationContext
    private val finderLock = Any()
    private val faceLock = Any()
    private val skinLock = Any()
    private val finder = SmallFaceDetector(appContext, log)
    private var landmarker: FaceLandmarker? = null
    private var segmenter: ImageSegmenter? = null

    override fun warm() {
        val blank = Bitmap.createBitmap(SkinModels.SKIN_SIDE, SkinModels.SKIN_SIDE, Bitmap.Config.ARGB_8888)
        boxes(blank)
        face(blank, FaceBox(64f, 64f, 128f, 128f))
        skin(blank)
        blank.recycle()
    }

    override fun boxes(frame: Bitmap): List<FaceBox> = synchronized(finderLock) { finder.detect(frame) }

    override fun face(frame: Bitmap, near: FaceBox): FaceData? {
        val crop = FarFaces.faceCrop(near, frame.width, frame.height)
        val k = maxOf(1f, CROP_EDGE.toFloat() / maxOf(crop.w, crop.h))
        val cut = Bitmap.createBitmap(frame, crop.x, crop.y, crop.w, crop.h, Matrix().apply { setScale(k, k) }, true)
        // Đóng MPImage là hủy luôn bitmap bên trong: không bao giờ đưa chính [frame] vào.
        val image = BitmapImageBuilder(if (cut === frame) frame.copy(Bitmap.Config.ARGB_8888, false) else cut).build()
        try {
            val result = synchronized(faceLock) { (landmarker ?: openLandmarker().also { landmarker = it }).detect(image) }
            return result.faceLandmarks().filter { it.size >= FaceMesh.COUNT }.map { points ->
                val xy = FloatArray(FaceMesh.COUNT * 2)
                for (i in 0 until FaceMesh.COUNT) {
                    xy[2 * i] = points[i].x()
                    xy[2 * i + 1] = points[i].y()
                }
                FarFaces.toImage(FaceData(xy), crop, frame.width, frame.height)
            }.map { it to FarFaces.boxOf(it, frame.width, frame.height).covers(near) }
                .filter { it.second > MIN_COVER }.maxByOrNull { it.second }?.first
        } finally {
            image.close()
        }
    }

    override fun skin(square: Bitmap): SkinProb {
        val image = BitmapImageBuilder(square.copy(Bitmap.Config.ARGB_8888, false)).build()
        try {
            val result = synchronized(skinLock) { (segmenter ?: openSegmenter().also { segmenter = it }).segment(image) }
            val masks = result.confidenceMasks().orElseThrow { IllegalStateException("bộ tách không trả xác suất") }
            try {
                check(masks.size > FACE_SKIN) { "bộ tách chỉ có ${masks.size} lớp" }
                val w = masks[0].width
                val h = masks[0].height
                val sum = FloatArray(w * h)
                for (k in intArrayOf(BODY_SKIN, FACE_SKIN)) {
                    val buf = ByteBufferExtractor.extract(masks[k]).duplicate().order(ByteOrder.nativeOrder())
                    buf.rewind()
                    require(buf.remaining() >= w * h * 4) { "mặt nạ ${w}x$h chỉ có ${buf.remaining()} byte" }
                    val f = buf.asFloatBuffer()
                    for (i in sum.indices) sum[i] += f.get(i)
                }
                return SkinProb(w, h, sum)
            } finally {
                masks.forEach { it.close() }
            }
        } finally {
            image.close()
        }
    }

    private fun openLandmarker(): FaceLandmarker {
        val options = FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("models/face_landmarker.task").build())
            .setRunningMode(RunningMode.IMAGE)
            .setNumFaces(FACES_PER_CROP)
            .build()
        return FaceLandmarker.createFromOptions(appContext, options).also { log("Làm đẹp video: nạp bộ đo mặt") }
    }

    private fun openSegmenter(): ImageSegmenter {
        val options = ImageSegmenter.ImageSegmenterOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("models/selfie_multiclass_256x256.tflite").build())
            .setRunningMode(RunningMode.IMAGE)
            .setOutputCategoryMask(false)
            .setOutputConfidenceMasks(true)
            .build()
        return ImageSegmenter.createFromOptions(appContext, options).also { log("Làm đẹp video: nạp bộ tách da") }
    }

    override fun release() {
        synchronized(finderLock) { finder.close() }
        synchronized(faceLock) {
            landmarker?.close()
            landmarker = null
        }
        synchronized(skinLock) {
            segmenter?.close()
            segmenter = null
        }
    }

    private companion object {
        const val CROP_EDGE = 256

        /** Mảnh cắt có thể dính cả người bên cạnh. */
        const val FACES_PER_CROP = 2
        const val MIN_COVER = 0.3f
        const val BODY_SKIN = 2
        const val FACE_SKIN = 3
    }
}
