package com.tetherlut.ptp.nikon

import com.tetherlut.ptp.CameraDriver
import com.tetherlut.ptp.CameraLook
import com.tetherlut.ptp.CameraSetupException
import com.tetherlut.ptp.CapturedImage
import com.tetherlut.ptp.ObjectInfo
import com.tetherlut.ptp.PtpCodes
import com.tetherlut.ptp.PtpException
import com.tetherlut.ptp.PtpLogger
import com.tetherlut.ptp.PtpSession
import com.tetherlut.ptp.RawNames
import com.tetherlut.ptp.RawPairer
import com.tetherlut.ptp.RemoteControl
import com.tetherlut.ptp.firstJpeg
import com.tetherlut.ptp.parseObjectInfo

class NikonDriver(
    private val session: PtpSession,
    private val clock: () -> Long = System::currentTimeMillis,
    private val logger: PtpLogger = PtpLogger { },
    private val sleeper: (Long) -> Unit = { Thread.sleep(it) },
) : CameraDriver, RemoteControl {
    override val brand: String = "Nikon"
    override val remote: RemoteControl get() = this

    private enum class EventSource { CHECK_EVENT, EVENT_EX, STANDARD }

    private class Queued(val handle: Int, val info: ObjectInfo?, val rawName: String?)

    private val rawPairer = RawPairer(clock)
    private val infos = HashMap<Int, ObjectInfo>()
    private val queue = ArrayDeque<Queued>()
    private var source = EventSource.CHECK_EVENT

    override fun connect() {
        remoteOn = false
        live = false
        locked = false
        recording = false
        try {
            session.open()
        } catch (e: PtpException) {
            throw CameraSetupException(
                "Máy Nikon từ chối kết nối. Đặt USB = MTP/PTP, tắt Wi-Fi/SnapBridge rồi cắm lại cáp.",
                e,
            )
        }
        try {
            setByte(PtpCodes.NIKON_PROP_RECORDING_MEDIA, PtpCodes.NIKON_RECORDING_MEDIA_CARD)
        } catch (e: PtpException) {
            logger.log("SetDevicePropValue 0xD10B RecordingMedia=0 thất bại (${e.message}) — bỏ qua")
        }
    }

    private fun setByte(prop: Int, value: Int) {
        session.commandWriteData(PtpCodes.SET_DEVICE_PROP_VALUE, listOf(prop), byteArrayOf(value.toByte()))
    }

    override fun pendingImages(): Int {
        for ((key, raw) in rawPairer.ready()) {
            val handle = key as Int
            queue.addLast(Queued(handle, infos.remove(handle), raw))
        }
        return queue.size
    }

    override fun downloadNext(onProgress: (Long, Long) -> Unit): CapturedImage {
        val item = queue.removeFirstOrNull() ?: error("Không có ảnh chờ tải")
        val info = item.info
            ?: parseObjectInfo(session.commandReadData(PtpCodes.GET_OBJECT_INFO, listOf(item.handle)))
        val bytes = session.commandReadData(PtpCodes.GET_OBJECT, listOf(item.handle), onProgress)
        return CapturedImage(
            fileName = info.fileName,
            rawFileName = item.rawName,
            bytes = bytes,
            width = info.imageWidth,
            height = info.imageHeight,
            captureDate = info.captureDate,
        )
    }

    override fun waitForActivity(timeoutMs: Int) {
        var waited = 0L
        while (true) {
            val step = minOf(100L, maxOf(0L, timeoutMs - waited))
            val started = clock()
            if (pollEvents(step.toInt())) return
            if (waited >= timeoutMs) return
            // pollEvent có thể trả null ngay (transport lỗi nhanh): ngủ nốt phần còn lại của bước.
            val remaining = if (source == EventSource.STANDARD) step - (clock() - started) else step
            if (remaining > 0) sleeper(remaining)
            waited += step
        }
    }

    /** Đọc event theo nguồn hiện tại; trả true nếu có ít nhất một ObjectAdded (kể cả loại bị bỏ qua). */
    private fun pollEvents(stepMs: Int): Boolean {
        val events = readEvents(stepMs)
        var any = false
        for (ev in events) {
            when (ev.code) {
                PtpCodes.NIKON_EVENT_MOVIE_STARTED -> recording = true
                PtpCodes.NIKON_EVENT_MOVIE_COMPLETE, PtpCodes.NIKON_EVENT_MOVIE_INTERRUPTED -> {
                    recording = false
                    movieClosed = true
                }
            }
            if (ev.code != PtpCodes.EVENT_OBJECT_ADDED || ev.params.isEmpty()) continue
            any = true
            handleObjectAdded(ev.params[0])
        }
        return any
    }

    private fun readEvents(stepMs: Int): List<PtpEvent> = if (remoteOn) session.quietly { readAnyEvents(stepMs) } else readAnyEvents(stepMs)

    private fun readAnyEvents(stepMs: Int): List<PtpEvent> {
        while (true) {
            try {
                return when (source) {
                    EventSource.CHECK_EVENT -> parseNikonCheckEvent(session.commandReadData(PtpCodes.NIKON_CHECK_EVENT))
                    EventSource.EVENT_EX -> parseNikonEventEx(session.commandReadData(PtpCodes.NIKON_GET_EVENT_EX))
                    EventSource.STANDARD -> listOfNotNull(session.pollEvent(stepMs)).map { PtpEvent(it.code, it.params) }
                }
            } catch (e: PtpException) {
                if (e.responseCode != PtpCodes.RESPONSE_OPERATION_NOT_SUPPORTED) throw e
                source = when (source) {
                    EventSource.CHECK_EVENT -> EventSource.EVENT_EX
                    EventSource.EVENT_EX -> EventSource.STANDARD
                    EventSource.STANDARD -> throw e
                }
                logger.log("Nikon: máy không hỗ trợ 0x%04X, chuyển sang %s".format(e.operation, source))
            }
        }
    }

    private fun handleObjectAdded(handle: Int) {
        val info = parseObjectInfo(session.commandReadData(PtpCodes.GET_OBJECT_INFO, listOf(handle)))
        logger.log("Nikon ObjectAdded: ${info.fileName} handle=0x%08X".format(handle))
        when {
            RawNames.isJpeg(info.fileName) -> {
                infos[handle] = info
                rawPairer.onJpeg(handle, info.fileName)
            }
            RawNames.isRaw(info.fileName) -> rawPairer.onRaw(info.fileName)
        }
    }

    // --- Điều khiển từ xa (thứ tự lệnh theo libgphoto2: camera_capture_preview, camera_nikon_capture, _put_Nikon_Movie) ---

    private var remoteOn = false
    private var live = false

    /** Đã chiếm quyền điều khiển (nút trên thân máy bị khóa cho tới khi trả lại). */
    private var locked = false
    private var recording = false
    private var movieClosed = false
    private var startedAt = 0L
    private var battery: Int? = null
    private var batteryAt = 0L
    private var problem: String? = null
    private val refusals = mutableSetOf<Int>()

    override val look: CameraLook
        get() = CameraLook(recording = recording, battery = battery, problemVi = problem)

    override fun begin() {
        remoteOn = true
        refusals.clear()
        problem = null
        readBattery()
        openLive()
    }

    override fun end() {
        if (!remoteOn) return
        // Tắt khung hình là máy ảnh dừng quay; để nguyên, lần begin/end sau sẽ tắt.
        if (recording) return
        if (live) attempt("tắt khung hình") { session.command(PtpCodes.NIKON_END_LIVE_VIEW) }
        live = false
        if (locked) attempt("trả quyền cho thân máy") { session.command(PtpCodes.NIKON_CHANGE_CAMERA_MODE, listOf(0)) }
        locked = false
        remoteOn = false
    }

    private fun attempt(what: String, block: () -> Unit): Boolean = try {
        block()
        true
    } catch (e: PtpException) {
        logger.log("Điều khiển từ xa: máy ảnh từ chối $what: ${e.message}")
        false
    }

    /**
     * Mở khung hình như người dùng vẫn để máy. Có đời máy chỉ chịu khi đặt nơi ghi là bộ nhớ trong và trao quyền cho máy
     * tính, nên bị từ chối thì thử cách đó rồi trả nơi ghi về thẻ ngay.
     */
    private fun openLive() {
        startedAt = clock()
        live = startLive()
        if (!live) {
            attempt("nơi ghi = bộ nhớ trong") { setByte(PtpCodes.NIKON_PROP_RECORDING_MEDIA, PtpCodes.NIKON_RECORDING_MEDIA_SDRAM) }
            locked = locked || attempt("quyền điều khiển") { session.command(PtpCodes.NIKON_CHANGE_CAMERA_MODE, listOf(1)) }
            live = startLive()
            attempt("nơi ghi = thẻ") { setByte(PtpCodes.NIKON_PROP_RECORDING_MEDIA, PtpCodes.NIKON_RECORDING_MEDIA_CARD) }
        }
        problem = if (live) null else reason(PtpCodes.NIKON_PROP_LIVE_VIEW_PROHIBIT, LIVE_PROHIBIT, "Máy Nikon chưa cho mở khung hình")
        // Khung đầu tiên sau khi mở có máy trả ảnh hỏng.
        if (live) liveFrame()
    }

    private fun startLive(): Boolean = attempt("mở khung hình") {
        try {
            session.command(PtpCodes.NIKON_START_LIVE_VIEW)
        } catch (e: PtpException) {
            if (e.responseCode != PtpCodes.RESPONSE_DEVICE_BUSY) throw e
        }
        ready(LIVE_WAIT_MS)
    }

    /** Hỏi DeviceReady tới khi máy rảnh. Ném mã cuối cùng nếu máy báo lỗi hoặc bận quá lâu. */
    private fun ready(timeoutMs: Long) = session.quietly {
        val end = clock() + timeoutMs
        while (true) {
            try {
                session.command(PtpCodes.NIKON_DEVICE_READY)
                break
            } catch (e: PtpException) {
                when (e.responseCode) {
                    // Máy rất cũ không có lệnh này; 0xA201 (Silent Release Busy) thì lặp mãi không hết, libgphoto2 coi là xong.
                    PtpCodes.RESPONSE_OPERATION_NOT_SUPPORTED, SILENT_RELEASE_BUSY -> break
                    PtpCodes.RESPONSE_DEVICE_BUSY, PtpCodes.NIKON_BULB_RELEASE_BUSY -> if (clock() >= end) throw e
                    else -> throw e
                }
            }
            sleeper(READY_POLL_MS)
        }
    }

    private fun readProp(prop: Int): Int? = try {
        session.commandReadData(PtpCodes.GET_DEVICE_PROP_VALUE, listOf(prop)).take(4)
            .foldIndexed(0) { i, v, b -> v or ((b.toInt() and 0xFF) shl (8 * i)) }
    } catch (e: PtpException) {
        null
    }

    private fun reason(prop: Int, known: List<Pair<Int, String>>, prefix: String): String {
        val bits = readProp(prop) ?: 0
        val why = known.firstOrNull { (bit, _) -> bits ushr bit and 1 == 1 }?.second
        logger.log("Điều khiển từ xa: %s, 0x%04X=0x%08X".format(prefix, prop, bits))
        return if (why != null) "$prefix: $why." else "$prefix."
    }

    private fun readBattery() {
        batteryAt = clock()
        session.quietly { readProp(PtpCodes.PROP_BATTERY) }?.takeIf { it in 0..100 }?.let { battery = it }
    }

    override fun liveFrame(): ByteArray? {
        if (clock() - batteryAt >= BATTERY_MS) readBattery()
        if (!live) {
            if (clock() - startedAt >= LIVE_RETRY_MS) openLive()
            if (!live) return null
        }
        return try {
            session.quietly { firstJpeg(session.commandReadData(PtpCodes.NIKON_GET_LIVE_VIEW_IMAGE)) }
        } catch (e: PtpException) {
            // Chụp xong hoặc chạy lâu quá thì máy tự tắt khung hình: mở lại ở lần hỏi sau.
            if (e.responseCode == PtpCodes.NIKON_NOT_LIVE_VIEW) {
                live = false
                startedAt = clock() - LIVE_RETRY_MS
            } else if (refusals.add(e.responseCode)) {
                logger.log("Khung hình trực tiếp: ${e.message}")
            }
            null
        }
    }

    override fun shoot(): Boolean {
        // Khi đang mở khung hình, lệnh chụp của Nikon không tự lấy nét.
        if (!autofocus()) return false
        try {
            capture(PtpCodes.NIKON_CAPTURE_NO_AF)
        } catch (e: PtpException) {
            when (e.responseCode) {
                PtpCodes.NIKON_INVALID_STATUS -> capture(PtpCodes.NIKON_CAPTURE_WITH_AF) // Nikon 1
                PtpCodes.RESPONSE_OPERATION_NOT_SUPPORTED -> captureOld()
                else -> throw e
            }
        }
        // Trong lúc phơi sáng máy ảnh trả lời "bận" cho mọi lệnh khác.
        attempt("chờ chụp xong") { ready(EXPOSURE_WAIT_MS) }
        return true
    }

    private fun capture(af: Int) {
        val end = clock() + CAPTURE_BUSY_MS
        while (true) {
            try {
                session.command(PtpCodes.NIKON_CAPTURE_REC_IN_MEDIA, listOf(af, 0))
                return
            } catch (e: PtpException) {
                if (e.responseCode != PtpCodes.RESPONSE_DEVICE_BUSY || clock() >= end) throw e
                sleeper(READY_POLL_MS)
            }
        }
    }

    /** Đời D90, D700 trở về trước: đóng khung hình rồi dùng lệnh chụp chuẩn, ảnh vào thẻ. */
    private fun captureOld() {
        if (live) attempt("tắt khung hình") { session.command(PtpCodes.NIKON_END_LIVE_VIEW) }
        live = false
        startedAt = clock() - LIVE_RETRY_MS
        attempt("chờ gương lật") { ready(LIVE_WAIT_MS) }
        session.command(PtpCodes.INITIATE_CAPTURE, listOf(0, 0))
    }

    override fun focus() {
        autofocus()
    }

    /** false chỉ khi máy ảnh báo rõ là không nét (0xA002). */
    private fun autofocus(): Boolean {
        if (readProp(PtpCodes.PROP_FOCUS_MODE) == MANUAL_FOCUS) return true
        return try {
            session.command(PtpCodes.NIKON_AF_DRIVE)
            ready(FOCUS_WAIT_MS)
            true
        } catch (e: PtpException) {
            logger.log("Nikon lấy nét: ${e.message}")
            e.responseCode != PtpCodes.NIKON_OUT_OF_FOCUS
        }
    }

    override fun record(on: Boolean): Boolean {
        if (recording == on) return true
        problem = null
        if (on) {
            if (!live) openLive()
            applicationMode(1)
            recording = attempt("quay") { session.command(PtpCodes.NIKON_START_MOVIE_REC_IN_CARD) }
            if (!recording) {
                problem = reason(PtpCodes.NIKON_PROP_MOVIE_PROHIBIT, MOVIE_PROHIBIT, "Máy Nikon chưa quay được")
                applicationMode(0)
            }
            return recording
        }
        movieClosed = false
        if (!attempt("dừng quay") { session.command(PtpCodes.NIKON_END_MOVIE_REC) }) return false
        recording = false
        // Máy ghi nốt tệp vào thẻ; trả chế độ sớm quá thì không đọc được thẻ.
        val end = clock() + MOVIE_CLOSE_MS
        while (!movieClosed && clock() < end) {
            pollEvents(0)
            if (!movieClosed) sleeper(EVENT_POLL_MS)
        }
        applicationMode(0)
        return true
    }

    /** Đời Z cần chế độ này mới cho quay từ cáp; máy khác không có thì bỏ qua. */
    private fun applicationMode(value: Int) {
        if (readProp(PtpCodes.NIKON_PROP_APPLICATION_MODE) != null) {
            attempt("chế độ ứng dụng = $value") { setByte(PtpCodes.NIKON_PROP_APPLICATION_MODE, value) }
        }
        attempt("đổi chế độ ứng dụng = $value") { session.command(PtpCodes.NIKON_CHANGE_APPLICATION_MODE, listOf(value)) }
    }

    override fun disconnect() = session.close()

    private companion object {
        const val SILENT_RELEASE_BUSY = 0xA201
        const val MANUAL_FOCUS = 1
        const val READY_POLL_MS = 20L
        const val EVENT_POLL_MS = 100L
        const val LIVE_WAIT_MS = 2_000L
        const val LIVE_RETRY_MS = 3_000L
        const val FOCUS_WAIT_MS = 5_000L
        const val CAPTURE_BUSY_MS = 2_000L
        const val EXPOSURE_WAIT_MS = 35_000L
        const val MOVIE_CLOSE_MS = 5_000L
        const val BATTERY_MS = 30_000L

        /** Bit của 0xD1A4 và 0xD0A4, theo libgphoto2; lý do hay gặp đứng trước. */
        val LIVE_PROHIBIT = listOf(
            8 to "hết pin", 17 to "máy quá nóng", 14 to "chưa có thẻ hoặc thẻ bị khóa", 18 to "thẻ bị khóa", 19 to "thẻ lỗi",
            20 to "thẻ chưa format", 22 to "máy đang lật gương", 5 to "vòng khẩu chưa về số nhỏ nhất", 31 to "vặn bánh xe sang P, A, S hoặc M",
            21 to "đang ở Bulb", 4 to "nút chụp đang bị nhấn", 24 to "ống kính chưa mở khóa",
        )
        val MOVIE_PROHIBIT = listOf(
            0 to "chưa có thẻ", 11 to "thẻ bị khóa", 1 to "thẻ lỗi", 2 to "thẻ chưa format", 3 to "thẻ đầy",
            13 to "gạt công tắc Lv trên máy sang quay phim", 12 to "đang phóng to khung hình", 9 to "máy đang ghi ảnh vào thẻ",
        )
    }
}
