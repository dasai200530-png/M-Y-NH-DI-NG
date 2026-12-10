package com.tetherlut.ptp

import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Phần hữu ích của dataset DeviceInfo (ISO 15740). Cố ý không giữ số serial. */
data class DeviceInfo(
    val manufacturer: String,
    val model: String,
    val deviceVersion: String,
    val operationsSupported: List<Int>,
    val eventsSupported: List<Int>,
    val devicePropertiesSupported: List<Int>,
)

private fun ByteBuffer.readU16Array(): List<Int> {
    val n = getInt().toLong() and 0xFFFFFFFFL
    if (n * 2 > remaining()) throw BufferUnderflowException()
    return List(n.toInt()) { getShort().toInt() and 0xFFFF }
}

/** Trả về null nếu dữ liệu bị cắt cụt hoặc sai định dạng. */
fun parseDeviceInfo(data: ByteArray): DeviceInfo? = try {
    val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
    buf.getShort() // StandardVersion
    buf.getInt() // VendorExtensionID
    buf.getShort() // VendorExtensionVersion
    buf.readPtpString() // VendorExtensionDesc
    buf.getShort() // FunctionalMode
    val ops = buf.readU16Array()
    val events = buf.readU16Array()
    val props = buf.readU16Array()
    buf.readU16Array() // CaptureFormats
    buf.readU16Array() // ImageFormats
    val manufacturer = buf.readPtpString()
    val model = buf.readPtpString()
    val version = buf.readPtpString()
    DeviceInfo(manufacturer, model, version, ops, events, props)
} catch (_: BufferUnderflowException) {
    null
}

private fun List<Int>.hex() = joinToString(" ") { "%04X".format(it) }

/** Đọc và ghi log GetDeviceInfo (0x1001); mọi lỗi chỉ ghi log, không ném ra ngoài. */
fun logDeviceInfo(session: PtpSession, logger: PtpLogger) {
    try {
        val data = session.commandReadData(PtpCodes.GET_DEVICE_INFO)
        val info = parseDeviceInfo(data)
        if (info == null) {
            logger.log("GetDeviceInfo: không giải mã được (${data.size} byte)")
            return
        }
        logger.log("GetDeviceInfo: hãng=${info.manufacturer} model=${info.model} firmware=${info.deviceVersion}")
        logger.log("GetDeviceInfo: operations=[${info.operationsSupported.hex()}]")
        logger.log("GetDeviceInfo: events=[${info.eventsSupported.hex()}]")
        logger.log("GetDeviceInfo: properties=[${info.devicePropertiesSupported.hex()}]")
    } catch (e: Exception) {
        logger.log("GetDeviceInfo: lỗi (bỏ qua): $e")
    }
}
