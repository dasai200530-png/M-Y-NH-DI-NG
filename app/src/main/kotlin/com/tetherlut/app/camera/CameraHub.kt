package com.tetherlut.app.camera

import android.content.Context
import android.content.Intent
import androidx.exifinterface.media.ExifInterface
import com.tetherlut.app.data.SessionRepository
import com.tetherlut.app.log.FileLogger
import com.tetherlut.app.storage.AppImageSink
import com.tetherlut.app.ui.StickyError
import com.tetherlut.app.usb.UsbCameraConnector
import com.tetherlut.edit.session.ExifTime
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.PhotoSource
import com.tetherlut.edit.store.SessionStore
import com.tetherlut.ptp.CameraController
import com.tetherlut.ptp.CameraState
import com.tetherlut.ptp.ImageSink
import com.tetherlut.ptp.ReceivedImage
import com.tetherlut.ptp.RemoteControl
import com.tetherlut.ptp.RemoteListener
import java.io.ByteArrayInputStream
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/** Một ảnh từ máy ảnh đã nằm trong buổi. */
class StoredShot(val file: File, val name: String, val takenAtMs: Long)

/**
 * Kết nối máy ảnh cho cả app (thay SpikeViewModel của kế hoạch 1). Ảnh nhận được ghi thẳng vào
 * `originals/` của Buổi đang mở rồi thêm vào Buổi đó. Tạo trên main thread ([UsbCameraConnector] yêu cầu).
 */
class CameraHub(
    context: Context,
    private val store: SessionStore,
    private val repository: SessionRepository,
    private val logger: FileLogger,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    // Lỗi không bắt được trong scope (kể cả OutOfMemoryError) chỉ ghi log, không làm sập app.
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> logger.log("CameraHub: lỗi nền $e") },
    )

    // CameraController gọi save() trên luồng IO của nó; Buổi đang mở được hỏi lại cho mỗi ảnh.
    private val sink = ImageSink { image ->
        val sessionId = runBlocking { repository.activeSessionId() }
        AppImageSink(store.originalsDir(sessionId)).save(image)
    }

    internal val controller = CameraController(scope, sink, logger)

    private val _stored = MutableSharedFlow<StoredShot>(extraBufferCapacity = 64)

    /** Ảnh vừa nhận, sau khi đã thêm vào buổi. */
    val stored: SharedFlow<StoredShot> = _stored.asSharedFlow()

    val state: StateFlow<CameraState> = controller.state

    /** Giữ màn hình sáng khi đang kết nối / nhận ảnh. */
    val keepScreenOn: StateFlow<Boolean> = state
        .map { it is CameraState.Connecting || it is CameraState.Connected || it is CameraState.Receiving }
        .stateIn(scope, SharingStarted.Eagerly, false)

    private val _problem = MutableStateFlow<String?>(null)
    val problem: StateFlow<String?> = _problem.asStateFlow()

    private val sticky = StickyError()
    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    // Đã từng kết nối được từ lần cắm gần nhất: để báo "vừa rút cáp" khác với "chưa cắm".
    private val _wasConnected = MutableStateFlow(false)
    val wasConnected: StateFlow<Boolean> = _wasConnected.asStateFlow()

    /** Ẩn cảnh báo "mất kết nối" (người dùng rút cáp có chủ ý). */
    fun dismissUnplugged() {
        _wasConnected.value = false
    }

    private val connector = UsbCameraConnector(
        context = context,
        onReady = { transport, vendorId ->
            _problem.value = null
            controller.start(transport, vendorId)
        },
        onProblem = { _problem.value = it },
        onDetached = { controller.stop() },
        logger = logger,
    )

    init {
        // Phải thu thập `received` TRƯỚC lần start() đầu tiên (SharedFlow bỏ giá trị khi chưa có subscriber).
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            controller.received.collect { r ->
                try {
                    onReceived(r)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    // Kể cả OutOfMemoryError: ghi log, tiếp tục nhận ảnh sau.
                    logger.log("Thêm ảnh ${r.image.fileName} vào buổi lỗi: $e")
                }
            }
        }
        scope.launch {
            var previous: CameraState? = null
            controller.state.collect { s ->
                if (s != previous && !(s is CameraState.Receiving && previous is CameraState.Receiving)) {
                    logger.log("Trạng thái: $s")
                }
                previous = s
                _lastError.value = sticky.onState(s)
                if (s is CameraState.Connected || s is CameraState.Receiving) _wasConnected.value = true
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

    fun startRemote(listener: RemoteListener) = controller.startRemote(listener)

    fun stopRemote(listener: RemoteListener) = controller.stopRemote(listener)

    fun remote(command: (RemoteControl) -> Unit): Boolean = controller.remote(command)

    private suspend fun onReceived(r: ReceivedImage) {
        val sessionDir = r.file.absoluteFile.parentFile?.let { d -> generateSequence(d) { it.parentFile } }
            ?.firstOrNull { it.name == "originals" }?.parentFile
        val sessionId = sessionDir?.name
        if (sessionId == null || store.sessionDir(sessionId).absoluteFile != sessionDir) {
            logger.log("Ảnh ${r.file.path} không nằm trong thư mục buổi nào, bỏ qua")
            return
        }
        val now = clock()
        val exifMs = try {
            val exif = ExifInterface(ByteArrayInputStream(r.image.bytes))
            ExifTime.parse(
                exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL),
                exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL),
                ZoneId.systemDefault(),
            )
        } catch (_: Exception) {
            null
        }
        val photo = Photo(
            id = UUID.randomUUID().toString(),
            file = r.file.absoluteFile.relativeTo(sessionDir).invariantSeparatorsPath,
            displayName = r.image.fileName,
            source = PhotoSource.CAMERA,
            captureTimeMs = exifMs ?: ptpDateMs(r.image.captureDate, ZoneId.systemDefault()) ?: now,
            addedAtMs = now,
            rawFileName = r.image.rawFileName,
        )
        logger.log(
            "Đã nhận ${r.image.fileName} raw=${r.image.rawFileName} ${r.image.bytes.size}B ${r.elapsedMs}ms " +
                "-> buổi $sessionId/${photo.file}",
        )
        repository.addPhotos(sessionId, listOf(photo))
        _stored.tryEmit(StoredShot(r.file, photo.displayName, photo.captureTimeMs))
    }

    companion object {
        private val PTP_DATE = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

        /** CaptureDate của PTP (`yyyyMMdd'T'HHmmss`, có thể kèm `.s` hoặc múi giờ – bỏ qua) → epoch ms. */
        fun ptpDateMs(captureDate: String, zone: ZoneId): Long? = try {
            LocalDateTime.parse(captureDate.trim().take(15), PTP_DATE).atZone(zone).toInstant().toEpochMilli()
        } catch (_: Exception) {
            null
        }
    }
}
