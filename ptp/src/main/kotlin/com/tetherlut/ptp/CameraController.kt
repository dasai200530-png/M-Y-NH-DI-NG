package com.tetherlut.ptp

import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

sealed interface CameraState {
    object Disconnected : CameraState
    data class Connecting(val brand: String) : CameraState
    data class Connected(val brand: String) : CameraState
    data class Receiving(val fileName: String?, val done: Long, val total: Long) : CameraState
    data class Error(val messageVi: String) : CameraState
}

data class ReceivedImage(val file: File, val image: CapturedImage, val elapsedMs: Long)

/**
 * Chạy vòng kết nối/nhận ảnh trên [scope] (app truyền scope dùng Dispatchers.IO).
 * Mọi lỗi được chuyển thành [CameraState.Error]; không ném exception ra ngoài scope.
 */
class CameraController(
    private val scope: CoroutineScope,
    private val sink: ImageSink,
    private val logger: PtpLogger,
    private val clock: () -> Long = System::currentTimeMillis,
    private val lookup: (Int) -> DriverLookup = DriverRegistry::lookup,
) {
    private val _state = MutableStateFlow<CameraState>(CameraState.Disconnected)
    val state: StateFlow<CameraState> = _state.asStateFlow()

    // Có bộ đệm + emit treo khi đầy: không bỏ ảnh. (SharedFlow vẫn bỏ khi không có subscriber nào.)
    private val _received = MutableSharedFlow<ReceivedImage>(extraBufferCapacity = 64)
    val received: SharedFlow<ReceivedImage> = _received.asSharedFlow()

    private var job: Job? = null
    private var transport: PtpTransport? = null

    /** Mỗi lần start()/stop()/lỗi tăng số này; vòng lặp cũ không được ghi state hay phát ảnh nữa. */
    private var generation = 0

    @Synchronized
    fun start(transport: PtpTransport, vendorId: Int) {
        teardown()
        when (val found = lookup(vendorId)) {
            is DriverLookup.Unsupported -> {
                _state.value = CameraState.Error(found.messageVi)
                closeQuietly(transport)
            }
            is DriverLookup.Supported -> {
                val session = PtpSession(transport, logger)
                val d = found.create(session, logger)
                this.transport = transport
                _state.value = CameraState.Connecting(d.brand)
                val gen = generation
                job = scope.launch { run(d, session, transport, gen) }
            }
        }
    }

    /** Không chặn: hủy job + đóng transport (làm vòng lặp đang bị chặn thoát ra); vòng lặp tự gọi driver.disconnect(). */
    @Synchronized
    fun stop() {
        teardown()
        _state.value = CameraState.Disconnected
    }

    private fun teardown() {
        generation++
        job?.cancel()
        job = null
        val t = transport
        transport = null
        if (t != null) closeQuietly(t)
    }

    @Synchronized
    private fun setState(gen: Int, s: CameraState): Boolean {
        if (gen != generation) return false
        _state.value = s
        return true
    }

    @Synchronized
    private fun isCurrent(gen: Int) = gen == generation

    /** Lỗi DeviceBusy (0x2019) là tạm thời khi đang chạy vòng nhận: chờ 200 ms rồi thử lại tối đa 5 lần. */
    private suspend fun <T> retryBusy(what: String, block: () -> T): T {
        var attempt = 0
        while (true) {
            try {
                return block()
            } catch (e: PtpException) {
                if (e.responseCode != PtpCodes.RESPONSE_DEVICE_BUSY || attempt >= BUSY_RETRIES) throw e
                attempt++
                logger.log("CameraController: $what gặp 0x2019 DeviceBusy, thử lại $attempt/$BUSY_RETRIES sau $BUSY_DELAY_MS ms")
                delay(BUSY_DELAY_MS)
            }
        }
    }

    private suspend fun run(d: CameraDriver, session: PtpSession, t: PtpTransport, gen: Int) {
        try {
            d.connect()
            logDeviceInfo(session, logger)
            if (!setState(gen, CameraState.Connected(d.brand))) throw CancellationException("stale")
            while (currentCoroutineContext().isActive) {
                var found = false
                while (retryBusy("pendingImages") { d.pendingImages() } > 0) {
                    found = true
                    receiveOne(d, gen)
                    currentCoroutineContext().ensureActive()
                }
                val t0 = clock()
                retryBusy("waitForActivity") { d.waitForActivity(POLL_MS) }
                val elapsed = clock() - t0
                if (!found && elapsed < POLL_MS) delay(POLL_MS - elapsed)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!currentCoroutineContext().isActive || !isCurrent(gen)) {
                return
            }
            fail(t, e, gen)
        } finally {
            // Mọi đường thoát (hủy, lỗi, state cũ, thoát bình thường): ngắt driver đúng một lần.
            disconnectQuietly(d)
        }
    }

    private suspend fun receiveOne(d: CameraDriver, gen: Int) {
        val detected = clock()
        if (!setState(gen, CameraState.Receiving(null, 0, 0))) throw CancellationException("stale")
        val image = retryBusy("downloadNext") {
            d.downloadNext { done, total -> setState(gen, CameraState.Receiving(null, done, total)) }
        }
        if (!setState(gen, CameraState.Receiving(image.fileName, image.bytes.size.toLong(), image.bytes.size.toLong()))) {
            throw CancellationException("stale")
        }
        val file = sink.save(image)
        if (!isCurrent(gen)) throw CancellationException("stale")
        _received.emit(ReceivedImage(file, image, clock() - detected))
        if (!setState(gen, CameraState.Connected(d.brand))) throw CancellationException("stale")
    }

    private fun fail(t: PtpTransport, e: Exception, gen: Int) {
        logger.log("CameraController: lỗi ${e::class.simpleName}: ${e.message}; nguyên nhân: ${e.cause}")
        val message = when (e) {
            is TransportException -> "Mất kết nối máy ảnh – kiểm tra cáp và OTG"
            is CameraSetupException -> e.hintVi
            is PtpException -> "Lỗi máy ảnh (mã 0x%04X) – rút cáp và cắm lại".format(e.responseCode)
            else -> "Lỗi không xác định – xem log"
        }
        synchronized(this) {
            if (gen != generation) return
            _state.value = CameraState.Error(message)
            generation++
            job = null
            transport = null
        }
        closeQuietly(t)
    }

    private fun disconnectQuietly(d: CameraDriver) {
        try {
            d.disconnect()
        } catch (e: Exception) {
            logger.log("CameraController: disconnect lỗi: $e")
        }
    }

    private fun closeQuietly(t: PtpTransport) {
        try {
            t.close()
        } catch (e: Exception) {
            logger.log("CameraController: đóng transport lỗi: $e")
        }
    }

    private companion object {
        const val POLL_MS = 500
        const val BUSY_RETRIES = 5
        const val BUSY_DELAY_MS = 200L
    }
}
