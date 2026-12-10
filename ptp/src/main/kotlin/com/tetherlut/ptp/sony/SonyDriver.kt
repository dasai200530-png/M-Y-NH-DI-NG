package com.tetherlut.ptp.sony

import com.tetherlut.ptp.CameraDriver
import com.tetherlut.ptp.CameraSetupException
import com.tetherlut.ptp.CapturedImage
import com.tetherlut.ptp.PtpCodes
import com.tetherlut.ptp.PtpException
import com.tetherlut.ptp.PtpLogger
import com.tetherlut.ptp.PtpSession
import com.tetherlut.ptp.parseObjectInfo
import com.tetherlut.ptp.rawNameForSony

class SonyDriver(
    private val session: PtpSession,
    private val logger: PtpLogger = PtpLogger { },
) : CameraDriver {
    override val brand: String = "Sony"

    private var eventCount = 0
    private var loggedMissingProp = false

    override fun connect() {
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
                "Máy Sony chưa ở chế độ PC Remote. Vào Menu → USB Connection → PC Remote, " +
                    "Still Img. Save Dest. = PC+Camera, RAW+J PC Save Img = JPEG Only.",
                e,
            )
        }
    }

    override fun pendingImages(): Int {
        val data = session.commandReadData(PtpCodes.SONY_SDIO_GET_ALL_EXT_DEVICE_PROP_INFO)
        val props = parseSonyAllProps(data)
        val v = props[PtpCodes.SONY_OBJECT_IN_MEMORY]
        if (v == null) {
            if (!loggedMissingProp) {
                loggedMissingProp = true
                logger.log(
                    "0x9209: không thấy 0xD215 (đọc được ${props.size} thuộc tính, ${data.size} byte) — dùng sự kiện 0xC201",
                )
            }
            return if (eventCount > 0) 1 else 0
        }
        val threshold = PtpCodes.SONY_OBJECT_IN_MEMORY_READY_THRESHOLD
        return if (v >= threshold) (v - threshold).toInt() else 0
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
        val event = session.pollEvent(timeoutMs)
        if (event != null && event.code == PtpCodes.SONY_EVENT_OBJECT_ADDED) eventCount++
    }

    override fun disconnect() = session.close()
}
