package com.tetherlut.ptp.canon

import com.tetherlut.ptp.CameraDriver
import com.tetherlut.ptp.CameraSetupException
import com.tetherlut.ptp.CapturedImage
import com.tetherlut.ptp.PtpCodes
import com.tetherlut.ptp.PtpException
import com.tetherlut.ptp.PtpLogger
import com.tetherlut.ptp.PtpSession
import com.tetherlut.ptp.RawNames
import com.tetherlut.ptp.RawPairer
import com.tetherlut.ptp.parseObjectInfo
import java.nio.ByteBuffer
import java.nio.ByteOrder

class CanonEosDriver(
    private val session: PtpSession,
    clock: () -> Long = System::currentTimeMillis,
    private val logger: PtpLogger = PtpLogger { },
    private val sleeper: (Long) -> Unit = { Thread.sleep(it) },
) : CameraDriver {
    override val brand: String = "Canon"

    private class Queued(val handle: Int, val jpegName: String, val rawName: String?)

    private val rawPairer = RawPairer(clock)
    private val jpegNames = HashMap<Int, String>()
    private val queue = ArrayDeque<Queued>()

    override fun connect() {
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
            val data = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(12)
                .putInt(PtpCodes.CANON_PROP_CAPTURE_DESTINATION)
                .putInt(PtpCodes.CANON_CAPTURE_DESTINATION_CARD)
                .array()
            session.commandWriteData(PtpCodes.CANON_EOS_SET_DEVICE_PROP_VALUE_EX, data = data)
        } catch (e: PtpException) {
            logger.log("0x9110 CaptureDestination=2 thất bại (${e.message}) — bỏ qua")
        }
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
            if (pollEvents()) return
            if (waited >= timeoutMs) return
            val step = minOf(100L, timeoutMs - waited)
            sleeper(step)
            waited += step
        }
    }

    /** Gọi GetEvent; trả true nếu có ít nhất một ObjectAdded (kể cả loại bị bỏ qua). */
    private fun pollEvents(): Boolean {
        val added = parseCanonEvents(session.commandReadData(PtpCodes.CANON_EOS_GET_EVENT))
        for (ev in added) {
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
        return added.isNotEmpty()
    }

    override fun disconnect() = session.close()
}
