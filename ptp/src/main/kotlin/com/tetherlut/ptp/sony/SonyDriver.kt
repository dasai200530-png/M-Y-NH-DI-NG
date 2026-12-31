package com.tetherlut.ptp.sony

import com.tetherlut.ptp.CameraDriver
import com.tetherlut.ptp.CameraLook
import com.tetherlut.ptp.CameraSetupException
import com.tetherlut.ptp.CapturedImage
import com.tetherlut.ptp.PtpCodes
import com.tetherlut.ptp.PtpException
import com.tetherlut.ptp.PtpLogger
import com.tetherlut.ptp.PtpSession
import com.tetherlut.ptp.RemoteControl
import com.tetherlut.ptp.parseObjectInfo
import com.tetherlut.ptp.rawNameForSony

class SonyDriver(
    private val session: PtpSession,
    private val logger: PtpLogger = PtpLogger { },
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleep: (Long) -> Unit = Thread::sleep,
) : CameraDriver, RemoteControl {
    override val brand: String = "Sony"
    override val remote: RemoteControl get() = this

    private var eventCount = 0
    private var loggedMissingProp = false
    private var loggedDump = false
    private var lastD215: Long? = null
    private var props: Map<Int, Long> = emptyMap()

    /** Đang điều khiển từ xa: hỏi máy ảnh dày hơn nên bớt ghi log. */
    private var remoteOn = false
    private var oldPriority: Long? = null
    private val liveRefusals = mutableSetOf<Int>()

    override fun connect() {
        loggedDump = false
        lastD215 = null
        remoteOn = false
        try {
            session.open()
            session.command(PtpCodes.SONY_SDIO_CONNECT, listOf(1, 0, 0))
            session.command(PtpCodes.SONY_SDIO_CONNECT, listOf(2, 0, 0))
            try {
                session.command(PtpCodes.SONY_SDIO_GET_EXT_DEVICE_INFO, listOf(PtpCodes.SONY_EXT_DEVICE_INFO_PARAM))
            } catch (e: PtpException) {
                session.command(PtpCodes.SONY_SDIO_GET_EXT_DEVICE_INFO, listOf(PtpCodes.SONY_EXT_DEVICE_INFO_PARAM_NEW))
            }
            session.command(PtpCodes.SONY_SDIO_CONNECT, listOf(3, 0, 0))
        } catch (e: PtpException) {
            throw CameraSetupException(
                "Máy Sony chưa ở chế độ PC Remote. Vào Menu và đặt: USB Connection = PC Remote; " +
                    "Still Img. Save Dest. = PC+Camera; RAW+J PC Save Img = JPEG Only; " +
                    "File Format = RAW & JPEG, rồi rút cáp ra cắm lại.",
                e,
            )
        }
    }

    private fun readProps(): Map<Int, Long> {
        val read = { session.commandReadData(PtpCodes.SONY_SDIO_GET_ALL_EXT_DEVICE_PROP_INFO) }
        val data = if (remoteOn) session.quietly(read) else read()
        if (!loggedDump) {
            loggedDump = true
            val shown = data.copyOf(minOf(data.size, HEX_DUMP_CAP))
            val cut = if (data.size > HEX_DUMP_CAP) " ... (cắt, tổng ${data.size} byte)" else ""
            logger.log("0x9209 hex (${data.size} byte): " + shown.joinToString(" ") { "%02X".format(it) } + cut)
        }
        return parseSonyAllProps(data).also {
            props = it
            propBytes = data.size
        }
    }

    private var propBytes = 0

    override fun pendingImages(): Int {
        val props = readProps()
        val v = props[PtpCodes.SONY_OBJECT_IN_MEMORY]
        if (v == null) {
            if (!loggedMissingProp) {
                loggedMissingProp = true
                logger.log(
                    "0x9209: không thấy 0xD215 (đọc được ${props.size} thuộc tính, $propBytes byte) — dùng sự kiện 0xC201",
                )
            }
            return if (eventCount > 0) 1 else 0
        }
        if (v != lastD215) {
            lastD215 = v
            logger.log("0xD215 D215=0x%X".format(v))
        }
        // Mặc nạ 16 bit: đúng dù máy báo kiểu có dấu hay không dấu.
        val masked = (v and 0xFFFF).toInt()
        val threshold = PtpCodes.SONY_OBJECT_IN_MEMORY_READY_THRESHOLD
        return if (masked >= threshold) masked - threshold else 0
    }

    override fun downloadNext(onProgress: (Long, Long) -> Unit): CapturedImage {
        val handle = PtpCodes.SONY_LIVE_OBJECT_HANDLE
        val info = parseObjectInfo(session.commandReadData(PtpCodes.GET_OBJECT_INFO, listOf(handle)))
        val bytes = session.commandReadData(PtpCodes.GET_OBJECT, listOf(handle), onProgress)
        if (eventCount > 0) eventCount--
        return CapturedImage(
            fileName = info.fileName,
            rawFileName = rawNameForSony(info.fileName),
            bytes = bytes,
            width = info.imageWidth,
            height = info.imageHeight,
            captureDate = info.captureDate,
        )
    }

    override fun waitForActivity(timeoutMs: Int) {
        var event = session.pollEvent(timeoutMs) ?: return
        var drained = 0
        while (true) {
            if (event.code == PtpCodes.SONY_EVENT_OBJECT_ADDED) eventCount++
            if (++drained >= MAX_DRAIN) return
            event = session.pollEvent(DRAIN_POLL_MS) ?: return
        }
    }

    // --- Điều khiển từ xa (thứ tự lệnh theo libgphoto2, mục camera_sony_capture và live view) ---

    override val look: CameraLook
        get() = CameraLook(
            recording = props[PtpCodes.SONY_MOVIE_STATE]?.let { it == 1L },
            movieDial = props[PtpCodes.PROP_EXPOSURE_PROGRAM]?.let { (it and 0xFFFF).toInt() in MOVIE_DIAL } ?: false,
            cardOnly = props[PtpCodes.SONY_SAVE_DESTINATION] == PtpCodes.SONY_SAVE_CARD_ONLY.toLong(),
            battery = props[PtpCodes.SONY_BATTERY]?.toInt()?.takeIf { it in 0..100 },
        )

    override fun begin() {
        remoteOn = true
        liveRefusals.clear()
        readProps()
        logger.log(
            "Điều khiển từ xa: " + REMOTE_PROPS.joinToString(" ") { p -> "%04X=%s".format(p, props[p]?.let { "0x%X".format(it) } ?: "không có") },
        )
        // Máy đời mới chỉ nghe lệnh từ cáp khi được đặt ưu tiên; trả lại như cũ ở end() để nút trên thân máy vẫn dùng bình thường.
        oldPriority = props[PtpCodes.SONY_PRIORITY_MODE]?.takeIf { it != PtpCodes.SONY_PRIORITY_APP.toLong() }
        if (oldPriority != null) setPriority(PtpCodes.SONY_PRIORITY_APP)
    }

    override fun end() {
        if (!remoteOn) return
        remoteOn = false
        oldPriority?.let { setPriority(it.toInt()) }
        oldPriority = null
    }

    private fun setPriority(value: Int) {
        try {
            session.commandWriteData(PtpCodes.SONY_SET_CONTROL_A, listOf(PtpCodes.SONY_PRIORITY_MODE), byteArrayOf(value.toByte()))
        } catch (e: PtpException) {
            logger.log("Điều khiển từ xa: không đặt được quyền ưu tiên = $value: ${e.message}")
        }
    }

    override fun liveFrame(): ByteArray? = try {
        session.quietly {
            val handle = listOf(PtpCodes.SONY_LIVE_VIEW_HANDLE)
            session.commandReadData(PtpCodes.GET_OBJECT_INFO, handle)
            sonyLiveJpeg(session.commandReadData(PtpCodes.GET_OBJECT, handle))
        }
    } catch (e: PtpException) {
        // Hỏi nhanh hơn máy ảnh vẽ thì bị từ chối, lần sau sẽ có. Mã lạ cũng chỉ mất hình, không được làm rớt kết nối.
        if (liveRefusals.add(e.responseCode)) logger.log("Khung hình trực tiếp: ${e.message}")
        null
    }

    override fun shoot(): Boolean = holding(PtpCodes.SONY_BUTTON_HALF_PRESS) {
        holding(PtpCodes.SONY_BUTTON_SHUTTER) {
            props[PtpCodes.PROP_FOCUS_MODE] == MANUAL_FOCUS || focused()
        }
    }

    override fun focus() {
        holding(PtpCodes.SONY_BUTTON_HALF_PRESS) { focused() }
    }

    private fun focused(): Boolean =
        waitProps(FOCUS_WAIT_MS) { it[PtpCodes.SONY_FOCUS_FOUND] in FOCUS_SETTLED } && props[PtpCodes.SONY_FOCUS_FOUND] != FOCUS_FAILED

    /**
     * Có máy hiểu nút quay là "giữ để quay, nhả để dừng", có máy là "mỗi lần nhấn thì đổi". Bấm theo kiểu thứ nhất rồi
     * nhìn 0xD21D; máy ảnh chưa làm theo thì thử kiểu thứ hai. Máy không báo 0xD21D thì tin vào kiểu thứ nhất.
     */
    override fun record(on: Boolean): Boolean {
        readProps()
        if (look.recording == on) return true
        val done: (Map<Int, Long>) -> Boolean = { m -> m[PtpCodes.SONY_MOVIE_STATE].let { it == null || (it == 1L) == on } }
        button(PtpCodes.SONY_BUTTON_MOVIE, if (on) PtpCodes.SONY_BUTTON_DOWN else PtpCodes.SONY_BUTTON_UP)
        if (waitProps(MOVIE_WAIT_MS, done)) return true
        if (!on) button(PtpCodes.SONY_BUTTON_MOVIE, PtpCodes.SONY_BUTTON_DOWN)
        button(PtpCodes.SONY_BUTTON_MOVIE, PtpCodes.SONY_BUTTON_UP)
        return waitProps(MOVIE_WAIT_MS, done)
    }

    /** Nhấn [prop], làm [block], rồi luôn nhả ra: nút kẹt ở trạng thái nhấn làm máy ảnh chụp liên tục. */
    private fun <T> holding(prop: Int, block: () -> T): T {
        button(prop, PtpCodes.SONY_BUTTON_DOWN)
        try {
            return block()
        } finally {
            button(prop, PtpCodes.SONY_BUTTON_UP)
        }
    }

    private fun button(prop: Int, value: Int) {
        val data = byteArrayOf(value.toByte(), 0)
        for (attempt in 1..BUTTON_TRIES) {
            try {
                session.commandWriteData(PtpCodes.SONY_SET_CONTROL_B, listOf(prop), data)
                return
            } catch (e: PtpException) {
                if (e.responseCode != PtpCodes.RESPONSE_DEVICE_BUSY || attempt == BUTTON_TRIES) throw e
                sleep(BUTTON_RETRY_MS)
            }
        }
    }

    private fun waitProps(timeoutMs: Long, done: (Map<Int, Long>) -> Boolean): Boolean {
        val end = clock() + timeoutMs
        while (true) {
            if (done(readProps())) return true
            if (clock() >= end) return false
            sleep(PROPS_POLL_MS)
        }
    }

    private companion object {
        const val MANUAL_FOCUS = 1L
        const val FOCUS_WAIT_MS = 1_000L
        const val MOVIE_WAIT_MS = 3_000L
        const val PROPS_POLL_MS = 30L
        const val BUTTON_TRIES = 10
        const val BUTTON_RETRY_MS = 50L

        /** 2 = AF-S đã nét, 3 = AF-S không nét được, 6 = AF-C đã nét: lấy nét xong, không cần giữ nút nữa. */
        val FOCUS_SETTLED = setOf(2L, 3L, 6L)
        const val FOCUS_FAILED = 3L

        /** Movie P/A/S/M/Scene và S&Q P/A/S/M. */
        val MOVIE_DIAL = (0x8050..0x8054).toSet() + (0x8084..0x8087)
        val REMOTE_PROPS = listOf(
            PtpCodes.PROP_FOCUS_MODE, PtpCodes.PROP_EXPOSURE_PROGRAM, PtpCodes.SONY_FOCUS_FOUND, PtpCodes.SONY_BATTERY,
            PtpCodes.SONY_MOVIE_STATE, PtpCodes.SONY_SAVE_DESTINATION, PtpCodes.SONY_PRIORITY_MODE,
        )
        const val HEX_DUMP_CAP = 4096
        const val MAX_DRAIN = 32
        const val DRAIN_POLL_MS = 20
    }

    override fun disconnect() = session.close()
}
