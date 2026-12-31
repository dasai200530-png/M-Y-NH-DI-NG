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
    const val INITIATE_CAPTURE = 0x100E
    const val GET_DEVICE_PROP_VALUE = 0x1015
    const val SET_DEVICE_PROP_VALUE = 0x1016

    // Response
    const val RESPONSE_OK = 0x2001
    const val RESPONSE_OPERATION_NOT_SUPPORTED = 0x2005
    const val RESPONSE_INVALID_OBJECT_HANDLE = 0x2009
    const val RESPONSE_ACCESS_DENIED = 0x200F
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

    // Thuộc tính chuẩn
    const val PROP_BATTERY = 0x5001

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

    // Sony, điều khiển từ xa. A = đặt giá trị cài đặt, B = bấm và nhả nút.
    const val SONY_SET_CONTROL_A = 0x9205
    const val SONY_SET_CONTROL_B = 0x9207
    const val SONY_LIVE_VIEW_HANDLE = 0xFFFFC002.toInt()
    const val SONY_BUTTON_UP = 1
    const val SONY_BUTTON_DOWN = 2
    const val SONY_BUTTON_HALF_PRESS = 0xD2C1
    const val SONY_BUTTON_SHUTTER = 0xD2C2
    const val SONY_BUTTON_MOVIE = 0xD2C8
    const val PROP_FOCUS_MODE = 0x500A
    const val PROP_EXPOSURE_PROGRAM = 0x500E
    const val SONY_FOCUS_FOUND = 0xD213
    const val SONY_BATTERY = 0xD218
    const val SONY_MOVIE_STATE = 0xD21D
    const val SONY_SAVE_DESTINATION = 0xD222
    const val SONY_SAVE_CARD_ONLY = 0x10
    const val SONY_PRIORITY_MODE = 0xD25A
    const val SONY_PRIORITY_APP = 1

    // Canon EOS
    const val CANON_EOS_SET_REMOTE_MODE = 0x9114
    const val CANON_EOS_SET_EVENT_MODE = 0x9115
    const val CANON_EOS_GET_EVENT = 0x9116
    const val CANON_EOS_SET_DEVICE_PROP_VALUE_EX = 0x9110
    const val CANON_PROP_CAPTURE_DESTINATION = 0xD11C
    const val CANON_CAPTURE_DESTINATION_CARD = 2
    const val CANON_EVENT_OBJECT_ADDED_EX = 0xC181
    const val CANON_EVENT_OBJECT_ADDED_EX64 = 0xC1A7

    // Canon EOS, điều khiển từ xa. EVF là khung hình trực tiếp (live view).
    const val CANON_EOS_REMOTE_RELEASE = 0x910F
    const val CANON_EOS_KEEP_DEVICE_ON = 0x911D
    const val CANON_EOS_REMOTE_RELEASE_ON = 0x9128
    const val CANON_EOS_REMOTE_RELEASE_OFF = 0x9129
    const val CANON_EOS_MOVIE_SWITCH_ON = 0x9133
    const val CANON_EOS_MOVIE_SWITCH_OFF = 0x9134
    const val CANON_EOS_SET_REQUEST_OLC = 0x913D
    const val CANON_EOS_GET_VIEWFINDER_DATA = 0x9153
    const val CANON_VIEWFINDER_PARAM = 0x00200000
    const val CANON_EVENT_PROP_VALUE_CHANGED = 0xC189
    const val CANON_EVENT_OLC_INFO_CHANGED = 0xC1A5
    const val CANON_PROP_EXPOSURE_MODE = 0xD105
    const val CANON_EXPOSURE_MODE_MOVIE = 0x14
    const val CANON_PROP_FOCUS_MODE = 0xD108
    const val CANON_FOCUS_MANUAL = 3
    const val CANON_PROP_BATTERY = 0xD111
    const val CANON_PROP_OLC_VERSION = 0xD199
    const val CANON_PROP_EVF_OUTPUT = 0xD1B0
    const val CANON_EVF_OUTPUT_PC = 2
    const val CANON_PROP_EVF_MODE = 0xD1B1
    const val CANON_PROP_EVF_RECORD = 0xD1B8
    const val CANON_EVF_RECORD_CARD = 4
    const val CANON_PROP_FOCUS_INFO = 0xD1D3

    // Nikon
    const val NIKON_CHECK_EVENT = 0x90C7
    const val NIKON_GET_EVENT_EX = 0x941C
    const val NIKON_PROP_RECORDING_MEDIA = 0xD10B
    const val NIKON_RECORDING_MEDIA_CARD = 0
    const val NIKON_RECORDING_MEDIA_SDRAM = 1

    // Nikon, điều khiển từ xa
    const val NIKON_AF_DRIVE = 0x90C1
    const val NIKON_CHANGE_CAMERA_MODE = 0x90C2
    const val NIKON_DEVICE_READY = 0x90C8
    const val NIKON_START_LIVE_VIEW = 0x9201
    const val NIKON_END_LIVE_VIEW = 0x9202
    const val NIKON_GET_LIVE_VIEW_IMAGE = 0x9203
    const val NIKON_CAPTURE_REC_IN_MEDIA = 0x9207
    const val NIKON_START_MOVIE_REC_IN_CARD = 0x920A
    const val NIKON_END_MOVIE_REC = 0x920B
    const val NIKON_CHANGE_APPLICATION_MODE = 0x9435
    const val NIKON_CAPTURE_NO_AF = 0xFFFFFFFF.toInt()
    const val NIKON_CAPTURE_WITH_AF = 0xFFFFFFFE.toInt()
    const val NIKON_PROP_LIVE_VIEW_PROHIBIT = 0xD1A4
    const val NIKON_PROP_MOVIE_PROHIBIT = 0xD0A4
    const val NIKON_PROP_APPLICATION_MODE = 0xD1F0
    const val NIKON_EVENT_MOVIE_INTERRUPTED = 0xC105
    const val NIKON_EVENT_MOVIE_COMPLETE = 0xC108
    const val NIKON_EVENT_MOVIE_STARTED = 0xC10A
    const val NIKON_OUT_OF_FOCUS = 0xA002
    const val NIKON_INVALID_STATUS = 0xA004
    const val NIKON_NOT_LIVE_VIEW = 0xA00B
    const val NIKON_BULB_RELEASE_BUSY = 0xA200
}
