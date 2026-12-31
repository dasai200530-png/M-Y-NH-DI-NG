package com.tetherlut.ptp

/** Máy Nikon giả theo libgphoto2, chưa được so với máy thật. */
class FakeNikonCamera(private val photo: ByteArray, private val live: ByteArray) : FakePtpCamera() {
    var focusWorks = true
    var focusMode = 0x8010

    /** Chỉ mở khung hình khi nơi ghi là bộ nhớ trong và đã chiếm quyền. */
    var picky = false
    var liveProhibit = 0
    var movieProhibit = 0

    /** Số lần hỏi DeviceReady còn báo bận sau mỗi lệnh lâu. */
    var slowness = 2

    /** Đời cũ: không có lệnh chụp vào thẻ 0x9207. */
    var old = false

    /** Chụp xong thì khung hình tự tắt. */
    var liveDropsAfterShot = false
    var hasApplicationMode = true

    var liveOn = false
        private set
    var locked = false
        private set
    var media = 0
        private set
    var recording = false
        private set
    var applicationMode = 0
        private set
    var liveServed = 0
        private set
    var shots = 0
        private set
    val commands = mutableListOf<Int>()
    private var busy = 0
    private var outOfFocus = false
    private val queue = mutableListOf<Pair<Int, Int>>()

    @Synchronized
    fun pressOnBody() = take()

    @Synchronized
    fun dropLive() {
        liveOn = false
    }

    private fun take() {
        shots++
        queue += PtpCodes.EVENT_OBJECT_ADDED to shots
        if (liveDropsAfterShot) liveOn = false
    }

    override fun carriesData(code: Int) = code == PtpCodes.SET_DEVICE_PROP_VALUE

    override fun handle(c: PtpContainer, sent: ByteArray): Int {
        if (c.code != PtpCodes.NIKON_DEVICE_READY && c.code != PtpCodes.NIKON_CHECK_EVENT) commands += c.code
        when (c.code) {
            PtpCodes.SET_DEVICE_PROP_VALUE -> when (c.params[0]) {
                PtpCodes.NIKON_PROP_RECORDING_MEDIA -> media = sent.le(0, 1)
                PtpCodes.NIKON_PROP_APPLICATION_MODE -> applicationMode = sent.le(0, 1)
            }
            PtpCodes.GET_DEVICE_PROP_VALUE -> data(
                c,
                when (c.params[0]) {
                    PtpCodes.PROP_BATTERY -> byteArrayOf(80)
                    PtpCodes.PROP_FOCUS_MODE -> Le().u16(focusMode).bytes()
                    PtpCodes.NIKON_PROP_LIVE_VIEW_PROHIBIT -> Le().u32(liveProhibit).bytes()
                    PtpCodes.NIKON_PROP_MOVIE_PROHIBIT -> Le().u32(movieProhibit).bytes()
                    PtpCodes.NIKON_PROP_APPLICATION_MODE -> if (hasApplicationMode) byteArrayOf(applicationMode.toByte()) else return 0x200A
                    else -> return 0x200A
                },
            )
            PtpCodes.NIKON_CHANGE_CAMERA_MODE -> locked = c.params[0] == 1
            PtpCodes.NIKON_CHANGE_APPLICATION_MODE -> return if (hasApplicationMode) PtpCodes.RESPONSE_OK else PtpCodes.RESPONSE_OPERATION_NOT_SUPPORTED
            PtpCodes.NIKON_START_LIVE_VIEW -> {
                if (liveProhibit != 0 || picky && !(media == 1 && locked)) return PtpCodes.NIKON_INVALID_STATUS
                liveOn = true
                busy = slowness
            }
            PtpCodes.NIKON_END_LIVE_VIEW -> liveOn = false
            PtpCodes.NIKON_DEVICE_READY -> {
                if (busy > 0) {
                    busy--
                    return PtpCodes.RESPONSE_DEVICE_BUSY
                }
                if (outOfFocus) {
                    outOfFocus = false
                    return PtpCodes.NIKON_OUT_OF_FOCUS
                }
            }
            PtpCodes.NIKON_GET_LIVE_VIEW_IMAGE -> {
                if (!liveOn) return PtpCodes.NIKON_NOT_LIVE_VIEW
                liveServed++
                data(c, ByteArray(384) { 7 } + live)
            }
            PtpCodes.NIKON_AF_DRIVE -> {
                busy = slowness
                outOfFocus = !focusWorks
            }
            PtpCodes.NIKON_CAPTURE_REC_IN_MEDIA -> {
                if (old) return PtpCodes.RESPONSE_OPERATION_NOT_SUPPORTED
                check(c.params == listOf(-1, 0))
                busy = slowness
                take()
            }
            PtpCodes.INITIATE_CAPTURE -> if (liveOn) return PtpCodes.NIKON_INVALID_STATUS else take()
            PtpCodes.NIKON_START_MOVIE_REC_IN_CARD -> {
                if (movieProhibit != 0 || !liveOn || hasApplicationMode && applicationMode != 1) return PtpCodes.NIKON_INVALID_STATUS
                recording = true
                queue += PtpCodes.NIKON_EVENT_MOVIE_STARTED to 0
            }
            PtpCodes.NIKON_END_MOVIE_REC -> {
                recording = false
                queue += PtpCodes.NIKON_EVENT_MOVIE_COMPLETE to 0
            }
            PtpCodes.NIKON_CHECK_EVENT -> {
                val o = Le().u16(queue.size)
                for ((code, param) in queue) o.u16(code).u32(param)
                queue.clear()
                data(c, o.bytes())
            }
            PtpCodes.GET_OBJECT_INFO -> data(c, objectInfo("DSC_%04d.JPG".format(c.params[0]), photo.size))
            PtpCodes.GET_OBJECT -> data(c, photo)
            PtpCodes.GET_DEVICE_INFO -> data(c, deviceInfo("Nikon Corporation", "Z50"))
        }
        return PtpCodes.RESPONSE_OK
    }
}
