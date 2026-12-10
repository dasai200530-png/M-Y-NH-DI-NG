package com.tetherlut.ptp

/** Hằng số giao thức PTP (ISO 15740) và mở rộng của Sony / Canon EOS / Nikon (theo libgphoto2 ptp.h). */
object PtpCodes {
    // USB interface PTP
    const val USB_CLASS_PTP = 6
    const val USB_SUBCLASS_PTP = 1
    const val USB_PROTOCOL_PTP = 1

    // Operation chuẩn
    const val GET_DEVICE_INFO = 0x1001
    const val OPEN_SESSION = 0x1002
    const val CLOSE_SESSION = 0x1003
    const val GET_OBJECT_INFO = 0x1008
    const val GET_OBJECT = 0x1009
    const val SET_DEVICE_PROP_VALUE = 0x1016

    // Response
    const val RESPONSE_OK = 0x2001
    const val RESPONSE_OPERATION_NOT_SUPPORTED = 0x2005
    const val RESPONSE_DEVICE_BUSY = 0x2019
    const val RESPONSE_SESSION_ALREADY_OPEN = 0x201E

    // Event chuẩn
    const val EVENT_OBJECT_ADDED = 0x4002

    // Object format
    const val FORMAT_JPEG = 0x3801
    const val FORMAT_UNDEFINED = 0x3000
    const val FORMAT_CANON_CR2 = 0xB103
    const val FORMAT_CANON_CR3 = 0xB108
    const val FORMAT_RAW_GENERIC = 0xB101

    // Vendor ID USB
    const val VENDOR_SONY = 0x054C
    const val VENDOR_CANON = 0x04A9
    const val VENDOR_NIKON = 0x04B0

    // Sony
    const val SONY_SDIO_CONNECT = 0x9201
    const val SONY_SDIO_GET_EXT_DEVICE_INFO = 0x9202
    const val SONY_SDIO_GET_ALL_EXT_DEVICE_PROP_INFO = 0x9209
    const val SONY_EVENT_OBJECT_ADDED = 0xC201
    const val SONY_OBJECT_IN_MEMORY = 0xD215
    const val SONY_OBJECT_IN_MEMORY_READY_THRESHOLD = 0x8000
    const val SONY_EXT_DEVICE_INFO_PARAM = 0xC8
    const val SONY_EXT_DEVICE_INFO_PARAM_NEW = 0x12C
    const val SONY_LIVE_OBJECT_HANDLE = 0xFFFFC001.toInt()

    // Canon EOS
    const val CANON_EOS_SET_REMOTE_MODE = 0x9114
    const val CANON_EOS_SET_EVENT_MODE = 0x9115
    const val CANON_EOS_GET_EVENT = 0x9116
    const val CANON_EOS_SET_DEVICE_PROP_VALUE_EX = 0x9110
    const val CANON_PROP_CAPTURE_DESTINATION = 0xD11C
    const val CANON_CAPTURE_DESTINATION_CARD = 2
    const val CANON_EVENT_OBJECT_ADDED_EX = 0xC181
    const val CANON_EVENT_OBJECT_ADDED_EX64 = 0xC1A7

    // Nikon
    const val NIKON_CHECK_EVENT = 0x90C7
    const val NIKON_GET_EVENT_EX = 0x941C
    const val NIKON_PROP_RECORDING_MEDIA = 0xD10B
    const val NIKON_RECORDING_MEDIA_CARD = 0
}
