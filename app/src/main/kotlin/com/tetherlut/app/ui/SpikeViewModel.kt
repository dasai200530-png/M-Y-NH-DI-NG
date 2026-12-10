package com.tetherlut.app.ui

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.os.Build
import com.tetherlut.BuildConfig
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import kotlinx.coroutines.withContext
import android.os.Environment
import androidx.lifecycle.AndroidViewModel
import com.tetherlut.app.log.FileLogger
import com.tetherlut.app.storage.AppImageSink
import com.tetherlut.app.usb.UsbCameraConnector
import com.tetherlut.ptp.CameraController
import com.tetherlut.ptp.CameraState
import com.tetherlut.ptp.ReceivedImage
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class LastImage(
    val fileName: String,
    val rawFileName: String?,
    val width: Int,
    val height: Int,
    val sizeBytes: Int,
    val elapsedMs: Long,
    val preview: Bitmap?,
)

data class ReceivedUi(val count: Int = 0, val last: LastImage? = null)

class SpikeViewModel(app: Application) : AndroidViewModel(app) {
    val logFile = File(app.filesDir, "logs/log.txt")
    private val logger = FileLogger(logFile)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val baseDir = app.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: app.filesDir
    private val controller = CameraController(scope, AppImageSink(baseDir), logger)

    val cameraState: StateFlow<CameraState> = controller.state

    private val _received = MutableStateFlow(ReceivedUi())
    val received: StateFlow<ReceivedUi> = _received.asStateFlow()

    private val _problem = MutableStateFlow<String?>(null)
    val problem: StateFlow<String?> = _problem.asStateFlow()

    private val sticky = StickyError()
    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val connector = UsbCameraConnector(
        context = app,
        onReady = { transport, vendorId ->
            _problem.value = null
            controller.start(transport, vendorId)
        },
        onProblem = { _problem.value = it },
        onDetached = { controller.stop() },
        logger = logger,
    )

    init {
        logger.log(
            "App: khởi động v${BuildConfig.VERSION_NAME} (${BuildConfig.GIT_SHA}), " +
                "thiết bị=${Build.MANUFACTURER} ${Build.MODEL}, Android SDK ${Build.VERSION.SDK_INT}, " +
                "thư mục ảnh=${baseDir.path}",
        )
        // Phải thu thập `received` TRƯỚC lần start() đầu tiên (SharedFlow bỏ giá trị khi chưa có subscriber).
        // UNDISPATCHED để chắc chắn đã đăng ký subscriber khi launch trả về.
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            controller.received.collect { onReceived(it) }
        }
        scope.launch {
            var previous: CameraState? = null
            controller.state.collect { s ->
                if (s != previous && !(s is CameraState.Receiving && previous is CameraState.Receiving)) {
                    logger.log("Trạng thái: $s")
                }
                previous = s
                _lastError.value = sticky.onState(s)
                // UsbCameraConnector bị giới hạn ở main thread.
                if (s is CameraState.Error) withContext(Dispatchers.Main) { connector.release() }
            }
        }
        connector.start()
    }

    fun onNewUsbIntent(intent: Intent?) = connector.handleIntent(intent)

    fun rescan() = connector.scan()

    /** Nút "Thử lại": cho phép kết nối lại cùng thiết bị rồi quét lại (chạy trên main thread). */
    fun retry() {
        logger.log("UI: bấm Thử lại")
        connector.release()
        connector.scan()
    }

    fun log(line: String) = logger.log(line)

    private fun onReceived(r: ReceivedImage) {
        val preview = try {
            decodePreview(r.image.bytes)
        } catch (e: Throwable) {
            logger.log("Giải mã ảnh xem trước lỗi: $e")
            null
        }
        val (width, height) = if (r.image.width > 0 && r.image.height > 0) {
            r.image.width to r.image.height
        } else {
            val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(r.image.bytes, 0, r.image.bytes.size, b)
            resolveDimensions(r.image.width, r.image.height, b.outWidth, b.outHeight)
        }
        val last = LastImage(
            fileName = r.image.fileName,
            rawFileName = r.image.rawFileName,
            width = width,
            height = height,
            sizeBytes = r.image.bytes.size,
            elapsedMs = r.elapsedMs,
            preview = preview,
        )
        logger.log("Đã nhận ${last.fileName} raw=${last.rawFileName} ${last.width}x${last.height} ${last.sizeBytes}B ${last.elapsedMs}ms -> ${r.file.path}")
        _received.update { it.copy(count = it.count + 1, last = last) }
    }

    private fun decodePreview(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        while (longest / sample > MAX_PX) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        return applyOrientation(bmp, bytes)
    }

    private fun applyOrientation(bmp: Bitmap, bytes: ByteArray): Bitmap {
        val orientation = try {
            ExifInterface(ByteArrayInputStream(bytes))
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (e: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
            else -> return bmp
        }
        return try {
            Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        } catch (e: OutOfMemoryError) {
            bmp
        }
    }

    override fun onCleared() {
        logger.log("App: onCleared")
        connector.stop()
        controller.stop()
        scope.cancel()
    }

    private companion object {
        const val MAX_PX = 2400
    }
}
