package com.tetherlut.ptp.nikon

import com.tetherlut.ptp.CameraDriver
import com.tetherlut.ptp.CameraSetupException
import com.tetherlut.ptp.CapturedImage
import com.tetherlut.ptp.ObjectInfo
import com.tetherlut.ptp.PtpCodes
import com.tetherlut.ptp.PtpException
import com.tetherlut.ptp.PtpLogger
import com.tetherlut.ptp.PtpSession
import com.tetherlut.ptp.RawNames
import com.tetherlut.ptp.RawPairer
import com.tetherlut.ptp.parseObjectInfo

class NikonDriver(
    private val session: PtpSession,
    private val clock: () -> Long = System::currentTimeMillis,
    private val logger: PtpLogger = PtpLogger { },
    private val sleeper: (Long) -> Unit = { Thread.sleep(it) },
) : CameraDriver {
    override val brand: String = "Nikon"

    private enum class EventSource { CHECK_EVENT, EVENT_EX, STANDARD }

    private class Queued(val handle: Int, val info: ObjectInfo?, val rawName: String?)

    private val rawPairer = RawPairer(clock)
    private val infos = HashMap<Int, ObjectInfo>()
    private val queue = ArrayDeque<Queued>()
    private var source = EventSource.CHECK_EVENT

    override fun connect() {
        try {
            session.open()
        } catch (e: PtpException) {
            throw CameraSetupException(
                "Máy Nikon từ chối kết nối. Đặt USB = MTP/PTP, tắt Wi-Fi/SnapBridge rồi cắm lại cáp.",
                e,
            )
        }
        try {
            session.commandWriteData(
                PtpCodes.SET_DEVICE_PROP_VALUE,
                listOf(PtpCodes.NIKON_PROP_RECORDING_MEDIA),
                byteArrayOf(PtpCodes.NIKON_RECORDING_MEDIA_CARD.toByte()),
            )
        } catch (e: PtpException) {
            logger.log("SetDevicePropValue 0xD10B RecordingMedia=0 thất bại (${e.message}) — bỏ qua")
        }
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
            if (ev.code != PtpCodes.EVENT_OBJECT_ADDED || ev.params.isEmpty()) continue
            any = true
            handleObjectAdded(ev.params[0])
        }
        return any
    }

    private fun readEvents(stepMs: Int): List<PtpEvent> {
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

    override fun disconnect() = session.close()
}
