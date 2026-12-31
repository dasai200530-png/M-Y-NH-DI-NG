package com.tetherlut.app.remote

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaActionSound
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Size
import android.view.OrientationEventListener
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.TorchState
import androidx.camera.core.UseCase
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.tetherlut.app.camera.StoredShot
import com.tetherlut.app.media.ExportNaming
import com.tetherlut.edit.remote.CamStatus
import com.tetherlut.edit.remote.ShootRig
import com.tetherlut.edit.remote.ShotKind
import java.io.File
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Việc camera làm: chụp, quay, hay chỉ lấy khung hình để đọc QR. */
enum class CameraUse { SHOOT, SCAN }

/** Camera báo lại. Trừ [onFrame] (luồng camera), mọi hàm gọi trên main thread. */
interface CameraEvents {
    fun onFrame(frame: Bitmap)
    fun onStatus(change: (CamStatus) -> CamStatus) = Unit

    /** [file] là JPEG tạm (người nhận lo xóa); null khi chụp hỏng. */
    fun onPhoto(file: File?) = Unit
    fun onRecording(ms: Long) = Unit

    /** [uri] = clip đã vào thư viện; null khi không quay được. */
    fun onRecorded(uri: Uri?, name: String, bytes: Long, ms: Long) = Unit
    fun onProblem(textVi: String) = Unit

    /** Khung hình JPEG của máy ảnh cắm cáp; gọi trên luồng máy ảnh. */
    fun onCameraFrame(jpeg: ByteArray) = Unit

    /** Ảnh của máy ảnh cắm cáp, đã nằm trong buổi (kể cả khi bấm nút trên thân máy ảnh). */
    fun onCameraShot(shot: StoredShot) = Unit

    /** Máy ảnh vừa quay xong một clip vào thẻ; [lastFrame] để làm ảnh đại diện. */
    fun onCameraClip(ms: Long, lastFrame: ByteArray?) = Unit
}

/** Thứ chụp được ở máy đặt trên tripod: camera điện thoại hoặc máy ảnh cắm cáp. Gọi trên main thread. */
interface LiveRig : ShootRig {
    /** Màn hình đang hiện. */
    fun start()

    /** App bị che. */
    fun stop()

    fun close()
}

/**
 * Camera của điện thoại qua CameraX. Không dùng Preview của CameraX: máy đặt trên tripod và máy cầm tay hiện cùng những
 * khung hình từ ImageAnalysis, cùng tỉ lệ với ảnh hoặc video sẽ lưu, nên thấy sao thì ra vậy.
 *
 * Tự làm [LifecycleOwner] để xoay màn hình (Activity dựng lại) không làm đứt đoạn đang quay. Gọi trên main thread.
 */
class LiveCamera(
    private val context: Context,
    private val use: CameraUse,
    private val events: CameraEvents,
    private val log: (String) -> Unit,
) : LifecycleOwner, LiveRig {
    private val registry = LifecycleRegistry(this).apply { currentState = Lifecycle.State.CREATED }
    override val lifecycle: Lifecycle get() = registry

    private val main = ContextCompat.getMainExecutor(context)

    /** Khung đến sau khi đã đóng thì bỏ, không ném lỗi trong luồng của CameraX. */
    private val frames = ThreadPoolExecutor(
        1, 1, 0, TimeUnit.SECONDS, LinkedBlockingQueue(), { Thread(it, "live-camera") }, ThreadPoolExecutor.DiscardPolicy(),
    )
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var analysis: ImageAnalysis? = null
    private var capture: ImageCapture? = null
    private var video: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var mode = ShotKind.PHOTO
    private var front = false
    private var rotation = 0
    private var started = false
    private var closed = false
    private var lastFrameMs = 0L

    /** Lần gắn camera hiện tại: khung hình đến muộn của lần trước (chế độ, ống kính cũ) bị bỏ. */
    @Volatile
    private var bindId = 0

    /** Đổi mỗi lần camera thôi sẵn sàng; khung hình đầu tiên sau đó báo sẵn sàng trở lại. */
    @Volatile
    private var generation = 0

    @Volatile
    private var readyFor = -1

    private val sound: MediaActionSound? by lazy {
        try {
            MediaActionSound().apply { load(MediaActionSound.SHUTTER_CLICK) }
        } catch (e: RuntimeException) {
            null
        }
    }

    private val turn = object : OrientationEventListener(context) {
        override fun onOrientationChanged(degrees: Int) {
            val next = CameraTurn.next(rotation, degrees)
            // Đang quay thì giữ hướng cũ: đổi giữa chừng làm hình trong clip bị nằm ngang.
            if (next == rotation || recording != null) return
            rotation = next
            applyRotation()
        }
    }

    override fun start() {
        if (closed || started) return
        started = true
        turn.enable()
        registry.currentState = Lifecycle.State.RESUMED
        if (provider != null) {
            if (camera == null) bind()
            return
        }
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (closed) return@addListener
            try {
                provider = future.get()
                bind()
            } catch (e: Exception) {
                fail("Không mở được camera", e)
            }
        }, main)
    }

    /** App bị che: Android không cho dùng camera nữa, đoạn đang quay được chốt lại và lưu. */
    override fun stop() {
        if (!started) return
        started = false
        turn.disable()
        notReady()
        registry.currentState = Lifecycle.State.CREATED
    }

    override fun close() {
        if (closed) return
        stop()
        closed = true
        registry.currentState = Lifecycle.State.DESTROYED
        analysis?.clearAnalyzer()
        provider?.unbind(*bound().toTypedArray())
        frames.shutdown()
        sound?.release()
    }

    private fun bound(): List<UseCase> = listOfNotNull(analysis, capture, video)

    private fun notReady() {
        generation++
        events.onStatus { it.copy(ready = false) }
    }

    private fun fail(textVi: String, e: Throwable? = null) {
        log("Camera điện thoại: $textVi${e?.let { " (${it.javaClass.simpleName}: ${it.message})" }.orEmpty()}")
        events.onProblem(textVi)
    }

    private fun selector(front: Boolean) = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA

    private fun bind() {
        val p = provider ?: return
        notReady()
        bindId++
        camera?.cameraInfo?.let {
            it.zoomState.removeObservers(this)
            it.torchState.removeObservers(this)
            it.cameraState.removeObservers(this)
        }
        p.unbind(*bound().toTypedArray())
        camera = null
        analysis = null
        capture = null
        video = null
        try {
            val hasBack = p.hasCamera(selector(false))
            val hasFront = p.hasCamera(selector(true))
            if (!hasBack && !hasFront) return fail("Máy này không có camera")
            if (front && !hasFront) front = false
            if (!front && !hasBack) front = true
            val wide = use == CameraUse.SHOOT && mode == ShotKind.VIDEO
            val ratio = if (wide) AspectRatio.RATIO_16_9 else AspectRatio.RATIO_4_3
            val a = analysisCase(ratio, if (wide) Size(1280, 720) else Size(960, 720))
            val cases = arrayListOf<UseCase>(a)
            if (use == CameraUse.SHOOT) {
                if (mode == ShotKind.PHOTO) {
                    capture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                        .setJpegQuality(97)
                        .setResolutionSelector(
                            ResolutionSelector.Builder()
                                .setAspectRatioStrategy(AspectRatioStrategy(ratio, AspectRatioStrategy.FALLBACK_RULE_AUTO))
                                .build(),
                        )
                        .setTargetRotation(rotation)
                        .build()
                        .also(cases::add)
                } else {
                    val recorder = Recorder.Builder()
                        .setQualitySelector(QualitySelector.from(Quality.FHD, FallbackStrategy.lowerQualityOrHigherThan(Quality.FHD)))
                        .build()
                    video = VideoCapture.withOutput(recorder).apply { targetRotation = rotation }.also(cases::add)
                }
            }
            analysis = a
            val c = p.bindToLifecycle(this, selector(front), *cases.toTypedArray())
            camera = c
            val info = c.cameraInfo
            val (nowMode, nowFront) = mode to front
            val torch = info.hasFlashUnit()
            events.onStatus {
                it.copy(mode = nowMode, front = nowFront, canFlip = hasBack && hasFront, hasTorch = torch, torch = false)
            }
            info.zoomState.observe(this) { z ->
                events.onStatus { it.copy(zoom = z.zoomRatio, minZoom = z.minZoomRatio, maxZoom = z.maxZoomRatio) }
            }
            info.torchState.observe(this) { t -> events.onStatus { it.copy(torch = t == TorchState.ON) } }
            info.cameraState.observe(this) { s -> onCameraState(s) }
        } catch (e: Exception) {
            // Kể cả IllegalArgumentException khi máy không chạy được bộ này.
            fail("Không mở được camera", e)
        }
    }

    private fun onCameraState(s: CameraState) {
        val error = s.error ?: return
        notReady()
        val text = when (error.code) {
            CameraState.ERROR_CAMERA_IN_USE, CameraState.ERROR_MAX_CAMERAS_IN_USE -> "App khác đang dùng camera"
            CameraState.ERROR_CAMERA_DISABLED -> "Camera đang bị khóa trong cài đặt máy"
            CameraState.ERROR_DO_NOT_DISTURB_MODE_ENABLED -> "Tắt chế độ Không làm phiền rồi mở lại"
            else -> "Camera gặp lỗi, mở lại màn này"
        }
        fail(text)
    }

    private fun analysisCase(ratio: Int, size: Size): ImageAnalysis = ImageAnalysis.Builder()
        .setResolutionSelector(
            ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy(ratio, AspectRatioStrategy.FALLBACK_RULE_AUTO))
                .setResolutionStrategy(ResolutionStrategy(size, ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                .build(),
        )
        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
        .setOutputImageRotationEnabled(true)
        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
        .setTargetRotation(rotation)
        .build()
        .apply {
            val id = bindId
            setAnalyzer(frames) { image -> image.use { if (id == bindId) onImage(it) } }
        }

    private fun onImage(image: ImageProxy) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastFrameMs < FRAME_MS) return
        lastFrameMs = now
        try {
            events.onFrame(image.toBitmap())
        } catch (e: OutOfMemoryError) {
            return // bỏ khung này
        }
        val gen = generation
        if (readyFor == gen) return
        readyFor = gen
        main.execute { if (started && generation == gen) events.onStatus { it.copy(ready = true) } }
    }

    private fun applyRotation() {
        analysis?.targetRotation = rotation
        capture?.targetRotation = rotation
        video?.targetRotation = rotation
    }

    // --- Lệnh ---

    override fun setMode(mode: ShotKind) {
        this.mode = mode
        bind()
    }

    override fun flip() {
        front = !front
        bind()
    }

    override fun zoom(ratio: Float) {
        camera?.cameraControl?.setZoomRatio(ratio)
    }

    override fun torch(on: Boolean) {
        camera?.cameraControl?.enableTorch(on)
    }

    override fun focus(x: Float, y: Float) {
        val c = camera ?: return
        val a = analysis ?: return
        val (u, v) = CameraTurn.toSensor(x, y, c.cameraInfo.getSensorRotationDegrees(rotation))
        val point = SurfaceOrientedMeteringPointFactory(1f, 1f, a).createPoint(u, v)
        c.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
    }

    override fun takePhoto() {
        val cap = capture ?: return events.onPhoto(null)
        val dir = File(context.cacheDir, "remote").apply { mkdirs() }
        val file = File(dir, "${UUID.randomUUID()}.jpg")
        cap.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(),
            main,
            object : ImageCapture.OnImageSavedCallback {
                override fun onCaptureStarted() {
                    sound?.play(MediaActionSound.SHUTTER_CLICK)
                }

                override fun onImageSaved(result: ImageCapture.OutputFileResults) = events.onPhoto(file)

                override fun onError(e: ImageCaptureException) {
                    file.delete()
                    fail("Không chụp được, bấm lại", e)
                    events.onPhoto(null)
                }
            },
        )
    }

    @SuppressLint("MissingPermission") // đã kiểm ở dưới
    override fun startRecording() {
        val v = video ?: return events.onRecorded(null, "", 0, 0)
        val name = "TetherLUT_${ShotNames.stamp(System.currentTimeMillis())}.mp4"
        val mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        try {
            val pending = v.output.prepareRecording(context, clipOptions(name))
            if (mic) pending.withAudioEnabled()
            recording = pending.start(main) { e ->
                when (e) {
                    is VideoRecordEvent.Start -> events.onRecording(0)
                    is VideoRecordEvent.Status -> events.onRecording(e.recordingStats.recordedDurationNanos / 1_000_000)
                    is VideoRecordEvent.Finalize -> onFinalized(e, name)
                }
            }
        } catch (e: Exception) {
            recording = null
            fail("Không quay được", e)
            events.onRecorded(null, name, 0, 0)
        }
    }

    override fun stopRecording() {
        recording?.stop()
    }

    private fun clipOptions(name: String): MediaStoreOutputOptions {
        val folder = ExportNaming.videoRelativePath("")
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, folder)
            } else {
                val dir = File(Environment.getExternalStorageDirectory(), folder).apply { mkdirs() }
                @Suppress("DEPRECATION")
                put(MediaStore.Video.Media.DATA, File(dir, name).path)
            }
        }
        return MediaStoreOutputOptions.Builder(context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(values)
            .build()
    }

    private fun onFinalized(e: VideoRecordEvent.Finalize, name: String) {
        recording = null
        turnNow()
        val uri = e.outputResults.outputUri.takeIf { it != Uri.EMPTY }
        val kept = uri != null && (!e.hasError() || e.error in KEPT_ERRORS)
        when {
            e.error == VideoRecordEvent.Finalize.ERROR_INSUFFICIENT_STORAGE -> fail("Máy quay hết bộ nhớ, đã dừng quay", e.cause)
            e.error == VideoRecordEvent.Finalize.ERROR_NO_VALID_DATA -> fail("Đoạn quay quá ngắn, chưa lưu được")
            !kept -> fail("Quay bị lỗi, đoạn này không lưu được", e.cause)
        }
        val s = e.recordingStats
        events.onRecorded(uri.takeIf { kept }, name, s.numBytesRecorded, s.recordedDurationNanos / 1_000_000)
    }

    /** Hướng máy có thể đã đổi trong lúc quay; lần đọc cảm biến kế tiếp sẽ cập nhật, chỉ cần gọi lại bộ nghe. */
    private fun turnNow() {
        if (!started) return
        turn.disable()
        turn.enable()
    }

    private companion object {
        /** Tối đa khoảng 20 khung mỗi giây: đủ mượt để căn khung, đỡ nóng máy. */
        const val FRAME_MS = 45L

        /** Bị dừng vì lý do ngoài ý muốn nhưng phần đã quay vẫn xem được. */
        val KEPT_ERRORS = setOf(
            VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE,
            VideoRecordEvent.Finalize.ERROR_INSUFFICIENT_STORAGE,
            VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED,
            VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED,
        )
    }
}
