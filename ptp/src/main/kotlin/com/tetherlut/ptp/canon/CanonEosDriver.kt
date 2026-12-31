package com.tetherlut.ptp.canon

import com.tetherlut.ptp.CameraDriver
import com.tetherlut.ptp.CameraLook
import com.tetherlut.ptp.CameraSetupException
import com.tetherlut.ptp.CapturedImage
import com.tetherlut.ptp.PtpCodes
import com.tetherlut.ptp.PtpException
import com.tetherlut.ptp.PtpLogger
import com.tetherlut.ptp.PtpSession
import com.tetherlut.ptp.RawNames
import com.tetherlut.ptp.RawPairer
import com.tetherlut.ptp.RemoteControl
import com.tetherlut.ptp.parseDeviceInfo
import com.tetherlut.ptp.parseObjectInfo
import java.nio.ByteBuffer
import java.nio.ByteOrder

class CanonEosDriver(
    private val session: PtpSession,
    private val clock: () -> Long = System::currentTimeMillis,
    private val logger: PtpLogger = PtpLogger { },
    private val sleeper: (Long) -> Unit = { Thread.sleep(it) },
) : CameraDriver, RemoteControl {
    override val brand: String = "Canon"
    override val remote: RemoteControl get() = this

    private class Queued(val handle: Int, val jpegName: String, val rawName: String?)

    private val rawPairer = RawPairer(clock)
    private val jpegNames = HashMap<Int, String>()
    private val queue = ArrayDeque<Queued>()

    private var props: Map<Int, Long> = emptyMap()
    private var remoteOn = false

    override fun connect() {
        props = emptyMap()
        remoteOn = false
        recording = null
        restore.clear()
        try {
            session.open()
            session.command(PtpCodes.CANON_EOS_SET_REMOTE_MODE, listOf(1))
            session.command(PtpCodes.CANON_EOS_SET_EVENT_MODE, listOf(1))
        } catch (e: PtpException) {
            throw CameraSetupException(
                "Máy Canon từ chối kết nối. Tắt Wi-Fi/Bluetooth trên máy (khi bật, cổng USB bị khóa), " +
                    "tắt Auto power off rồi cắm lại cáp.",
                e,
            )
        }
        try {
            setProp(PtpCodes.CANON_PROP_CAPTURE_DESTINATION, PtpCodes.CANON_CAPTURE_DESTINATION_CARD)
        } catch (e: PtpException) {
            logger.log("0x9110 CaptureDestination=2 thất bại (${e.message}) — bỏ qua")
        }
    }

    private fun setProp(prop: Int, value: Int) {
        val data = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putInt(12).putInt(prop).putInt(value).array()
        session.commandWriteData(PtpCodes.CANON_EOS_SET_DEVICE_PROP_VALUE_EX, data = data)
    }

    override fun pendingImages(): Int {
        for ((key, raw) in rawPairer.ready()) {
            val handle = key as Int
            queue.addLast(Queued(handle, jpegNames.remove(handle) ?: "", raw))
        }
        return queue.size
    }

    override fun downloadNext(onProgress: (Long, Long) -> Unit): CapturedImage {
        val item = queue.removeFirstOrNull() ?: error("Không có ảnh chờ tải")
        val info = parseObjectInfo(session.commandReadData(PtpCodes.GET_OBJECT_INFO, listOf(item.handle)))
        val bytes = session.commandReadData(PtpCodes.GET_OBJECT, listOf(item.handle), onProgress)
        return CapturedImage(
            fileName = info.fileName.ifEmpty { item.jpegName },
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
            if (readChanges().added.isNotEmpty()) return
            if (waited >= timeoutMs) return
            val step = minOf(100L, timeoutMs - waited)
            sleeper(step)
            waited += step
        }
    }

    /** Gọi GetEvent một lần: xếp ảnh mới vào hàng chờ và ghi nhớ thuộc tính vừa đổi. */
    private fun readChanges(): CanonChanges {
        val read = { session.commandReadData(PtpCodes.CANON_EOS_GET_EVENT) }
        val changes = parseCanonChanges(if (remoteOn) session.quietly(read) else read(), props[PtpCodes.CANON_PROP_OLC_VERSION]?.toInt() ?: 0)
        if (changes.props.isNotEmpty()) props = props + changes.props
        changes.props[PtpCodes.CANON_PROP_EVF_RECORD]?.let { recording = it == PtpCodes.CANON_EVF_RECORD_CARD.toLong() }
        for (ev in changes.added) {
            logger.log("Canon ObjectAdded: ${ev.fileName} handle=0x%08X format=0x%04X size=%d".format(ev.handle, ev.format, ev.size))
            val isRaw = RawNames.isRaw(ev.fileName) ||
                (!RawNames.isJpeg(ev.fileName) &&
                    (ev.format == PtpCodes.FORMAT_CANON_CR2 || ev.format == PtpCodes.FORMAT_CANON_CR3))
            val isJpeg = !isRaw && (RawNames.isJpeg(ev.fileName) ||
                (ev.fileName.substringAfterLast('.', "").isEmpty() && ev.format == PtpCodes.FORMAT_JPEG))
            when {
                isJpeg -> {
                    jpegNames[ev.handle] = ev.fileName
                    rawPairer.onJpeg(ev.handle, ev.fileName)
                }
                isRaw -> rawPairer.onRaw(ev.fileName)
            }
        }
        return changes
    }

    // --- Điều khiển từ xa (thứ tự lệnh theo libgphoto2: camera_capture_preview, camera_trigger_canon_eos_capture) ---

    private var recording: Boolean? = null

    /** Dòng EOS M, PowerShot G và SX: nhấn thẳng hết nút, và phải đổi chế độ kết nối mới có khung hình. */
    private var mirrorlessM = false
    private var problem: String? = null

    /** Cài đặt đã đổi khi mở khung hình, trả lại ở [end]. */
    private val restore = LinkedHashMap<Int, Int>()
    private var movieSwitched = false
    private var keepOnAt: Long? = null
    private val refusals = mutableSetOf<Int>()

    override val look: CameraLook
        get() = CameraLook(
            recording = recording,
            movieDial = props[PtpCodes.CANON_PROP_EXPOSURE_MODE] == PtpCodes.CANON_EXPOSURE_MODE_MOVIE.toLong(),
            battery = BATTERY[props[PtpCodes.CANON_PROP_BATTERY]?.toInt()],
            problemVi = problem,
        )

    override fun begin() {
        remoteOn = true
        refusals.clear()
        problem = null
        keepOnAt = clock()
        var model = ""
        attempt("GetDeviceInfo") { model = parseDeviceInfo(session.commandReadData(PtpCodes.GET_DEVICE_INFO))?.model.orEmpty() }
        mirrorlessM = M_LIKE.any { model.startsWith(it) }
        logger.log("Điều khiển từ xa: model=$model, kiểu EOS M=$mirrorlessM")
        if (mirrorlessM && model != M6_MARK_II) {
            attempt("chế độ kết nối EOS M") { session.command(PtpCodes.CANON_EOS_SET_REMOTE_MODE, listOf(M_REMOTE_MODE)) }
            attempt("chế độ sự kiện EOS M") { session.command(PtpCodes.CANON_EOS_SET_EVENT_MODE, listOf(2)) }
        }
        // Xin báo kết quả lấy nét; máy cũ không có lệnh này thì chờ theo vùng nét.
        attempt("OLCInfo") { session.command(PtpCodes.CANON_EOS_SET_REQUEST_OLC, listOf(OLC_ALL)) }
        // Máy đời mới có lúc trả danh sách rỗng ở lần hỏi đầu vì bị hỏi quá sớm.
        var tries = 0
        while (true) {
            readChanges()
            if (PtpCodes.CANON_PROP_EVF_OUTPUT in props || ++tries > EVF_TRIES) break
            sleeper(EVF_RETRY_MS)
        }
        if (props[PtpCodes.CANON_PROP_EVF_MODE] == 0L) change(PtpCodes.CANON_PROP_EVF_MODE, 1, 0)
        val output = props[PtpCodes.CANON_PROP_EVF_OUTPUT]?.toInt() ?: 0
        if (mirrorlessM && model != M6_MARK_II) {
            change(PtpCodes.CANON_PROP_EVF_OUTPUT, M_EVF_OUTPUT, 0)
        } else if (output and 1.inv() == 0) {
            change(PtpCodes.CANON_PROP_EVF_OUTPUT, PtpCodes.CANON_EVF_OUTPUT_PC, output)
        }
        logger.log("Điều khiển từ xa: " + REMOTE_PROPS.joinToString(" ") { p -> "%04X=%s".format(p, props[p]?.let { "0x%X".format(it) } ?: "không có") })
    }

    private fun change(prop: Int, value: Int, old: Int) {
        attempt("0x%04X = %d".format(prop, value)) {
            setProp(prop, value)
            restore.putIfAbsent(prop, old)
        }
    }

    /** Lệnh phụ: máy ảnh từ chối thì ghi log rồi đi tiếp. */
    private fun attempt(what: String, block: () -> Unit): Boolean = try {
        block()
        true
    } catch (e: PtpException) {
        logger.log("Điều khiển từ xa: máy ảnh từ chối $what: ${e.message}")
        false
    }

    override fun end() {
        if (!remoteOn) return
        // Tắt khung hình là máy ảnh dừng quay; để nguyên, lần begin/end sau sẽ trả lại.
        if (recording == true) return
        for ((prop, old) in restore.entries.reversed()) attempt("trả lại 0x%04X".format(prop)) { setProp(prop, old) }
        restore.clear()
        attempt("tắt OLCInfo") { session.command(PtpCodes.CANON_EOS_SET_REQUEST_OLC, listOf(0)) }
        if (mirrorlessM) {
            attempt("chế độ sự kiện") { session.command(PtpCodes.CANON_EOS_SET_EVENT_MODE, listOf(1)) }
            attempt("chế độ kết nối") { session.command(PtpCodes.CANON_EOS_SET_REMOTE_MODE, listOf(1)) }
        }
        remoteOn = false
    }

    override fun liveFrame(): ByteArray? {
        // Không nhắc thì máy ảnh tự tắt nguồn giữa chừng.
        keepOnAt?.let {
            if (clock() - it >= KEEP_ON_MS) keepOnAt = if (attempt("giữ máy bật") { session.quietly { session.command(PtpCodes.CANON_EOS_KEEP_DEVICE_ON) } }) clock() else null
        }
        return try {
            session.quietly {
                canonLiveJpeg(session.commandReadData(PtpCodes.CANON_EOS_GET_VIEWFINDER_DATA, listOf(PtpCodes.CANON_VIEWFINDER_PARAM, 0, 0)))
            }
        } catch (e: PtpException) {
            // 0xA102 và DeviceBusy là "chưa có khung"; mã lạ cũng chỉ mất hình, không được làm rớt kết nối.
            if (refusals.add(e.responseCode)) logger.log("Khung hình trực tiếp: ${e.message}")
            null
        }
    }

    override fun shoot(): Boolean {
        readChanges()
        if (mirrorlessM) return shootM()
        try {
            press(HALF)
        } catch (e: PtpException) {
            if (e.responseCode != PtpCodes.RESPONSE_OPERATION_NOT_SUPPORTED) throw e
            return shootOld()
        }
        try {
            if (!focused()) return false
            press(FULL)
            release(FULL)
        } finally {
            release(HALF)
        }
        return true
    }

    /** Máy trước 2009 không có nửa nút: một lệnh vừa lấy nét vừa chụp, trả lời bằng mã. */
    private fun shootOld(): Boolean {
        val result = session.command(PtpCodes.CANON_EOS_REMOTE_RELEASE).params.firstOrNull() ?: 0
        if (result != 0) logger.log("Canon RemoteRelease trả 0x%X".format(result))
        return result == 0
    }

    private fun shootM(): Boolean {
        press(HALF or FULL)
        try {
            var state = 0
            // 2 = nửa nút, 7 = đang đếm giờ, 4 = đã chụp, còn lại là không nét.
            waitChanges(FOCUS_WAIT_MS) { c ->
                c.button?.let { state = it }
                state != 0 && state != 2 && state != 7
            }
            return state == 4 || state == 7
        } finally {
            release(HALF or FULL)
        }
    }

    override fun focus() {
        val button = if (mirrorlessM) return else HALF
        press(button)
        try {
            focused()
        } finally {
            release(button)
        }
    }

    /** false chỉ khi máy ảnh báo rõ là không nét; máy không báo gì thì vẫn nhấn tiếp. */
    private fun focused(): Boolean {
        val manual = props[PtpCodes.CANON_PROP_FOCUS_MODE] == PtpCodes.CANON_FOCUS_MANUAL.toLong()
        var focus: CanonFocus? = null
        waitChanges(if (manual) MANUAL_WAIT_MS else FOCUS_WAIT_MS) { c ->
            focus = c.focus
            focus != null
        }
        return manual || focus != CanonFocus.FAILED
    }

    private fun press(button: Int) {
        session.command(PtpCodes.CANON_EOS_REMOTE_RELEASE_ON, listOf(button, 0))
    }

    private fun release(button: Int) {
        attempt("nhả nút $button") { session.command(PtpCodes.CANON_EOS_REMOTE_RELEASE_OFF, listOf(button)) }
    }

    /**
     * Quay vào thẻ. Bánh xe đang ở chế độ ảnh thì nhiều máy từ chối: thử gạt công tắc quay bằng lệnh rồi bấm lại một lần.
     */
    override fun record(on: Boolean): Boolean {
        readChanges()
        problem = null
        if (recording == on || (!on && recording == null)) return true
        val target = if (on) PtpCodes.CANON_EVF_RECORD_CARD else 0
        val set = { attempt("quay = $on") { setProp(PtpCodes.CANON_PROP_EVF_RECORD, target) } }
        var ok = set()
        if (!ok && on && attempt("công tắc quay") { session.command(PtpCodes.CANON_EOS_MOVIE_SWITCH_ON) }) {
            movieSwitched = true
            sleeper(SWITCH_MS)
            ok = set()
        }
        if (ok) {
            recording = on
            // Máy ảnh báo lại giá trị thật; máy không báo gì thì tin vào lệnh đã nhận.
            waitChanges(RECORD_WAIT_MS) { PtpCodes.CANON_PROP_EVF_RECORD in it.props }
        } else if (on) {
            problem = "Canon không cho quay: vặn bánh xe hoặc gạt công tắc sang quay phim rồi bấm lại."
        }
        if (recording != true && movieSwitched) {
            movieSwitched = false
            attempt("trả công tắc quay") { session.command(PtpCodes.CANON_EOS_MOVIE_SWITCH_OFF) }
        }
        return ok && recording == on
    }

    private fun waitChanges(timeoutMs: Long, done: (CanonChanges) -> Boolean) {
        val end = clock() + timeoutMs
        while (!done(readChanges()) && clock() < end) sleeper(EVENT_POLL_MS)
    }

    override fun disconnect() = session.close()

    private companion object {
        const val HALF = 1
        const val FULL = 2
        const val FOCUS_WAIT_MS = 2_000L
        const val MANUAL_WAIT_MS = 100L
        const val RECORD_WAIT_MS = 1_500L
        const val EVENT_POLL_MS = 20L
        const val SWITCH_MS = 500L
        const val KEEP_ON_MS = 5_000L
        const val EVF_TRIES = 10
        const val EVF_RETRY_MS = 50L
        const val OLC_ALL = 0x1FFF
        const val M_REMOTE_MODE = 0x15
        const val M_EVF_OUTPUT = 8
        const val M6_MARK_II = "Canon EOS M6 Mark II"
        val M_LIKE = listOf("Canon EOS M", "Canon PowerShot SX", "Canon PowerShot G", "Canon Digital IXUS")

        /** Canon chỉ báo mức pin, không báo phần trăm. */
        val BATTERY = mapOf(0 to 10, 5 to 25, 1 to 50, 4 to 75, 2 to 100)
        val REMOTE_PROPS = listOf(
            PtpCodes.CANON_PROP_EXPOSURE_MODE, PtpCodes.CANON_PROP_FOCUS_MODE, PtpCodes.CANON_PROP_BATTERY, PtpCodes.CANON_PROP_OLC_VERSION,
            PtpCodes.CANON_PROP_EVF_OUTPUT, PtpCodes.CANON_PROP_EVF_MODE, PtpCodes.CANON_PROP_EVF_RECORD,
        )
    }
}
