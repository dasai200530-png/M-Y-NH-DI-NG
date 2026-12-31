package com.tetherlut.ptp

/** Máy Canon EOS giả theo libgphoto2, chưa được so với máy thật. */
class FakeCanonCamera(
    private val photo: ByteArray,
    private val live: ByteArray,
    private val model: String = "Canon EOS 700D",
) : FakePtpCamera() {
    /** null: máy không báo gì khi lấy nét. */
    var focusWorks: Boolean? = true
    var hasHalfPress = true

    /** Máy chỉ cho quay khi công tắc đang ở quay phim. */
    var needsMovieSwitch = false
    var refusesMovie = false
    var movieSwitch = false
        private set
    var focusMode = 0
    var liveServed = 0
        private set
    var shots = 0
        private set
    val pressed = mutableListOf<String>()
    val held = mutableSetOf<Int>()
    val props = linkedMapOf(0xD199 to 17, 0xD105 to 1, 0xD111 to 4, 0xD1B0 to 0, 0xD1B1 to 0, 0xD1B8 to 0)
    val recording get() = props[0xD1B8] == 4
    var remoteMode = 0
        private set
    var eventMode = 0
        private set
    private var olc = false
    private val changes = mutableListOf<ByteArray>()
    private var first = true

    private fun record(type: Int, body: ByteArray) = Le().u32(body.size + 8).u32(type).raw(body).bytes()

    private fun set(prop: Int, value: Int) {
        props[prop] = value
        changes += record(0xC189, Le().u32(prop).u32(value).bytes())
    }

    /** OLCInfo có hai mục đứng trước mục cần đọc, để bài thử bắt được lỗi tính vị trí. */
    private fun olc(mask: Int, body: ByteArray) {
        if (olc) changes += record(0xC1A5, Le().u32(body.size + 8).u16(mask).u16(0).raw(body).bytes())
    }

    @Synchronized
    fun pressOnBody() = take()

    @Synchronized
    fun pressMovieOnBody() = set(0xD1B8, if (recording) 0 else 4)

    private fun take() {
        shots++
        val name = "IMG_%04d.JPG".format(shots)
        changes += record(
            0xC181,
            Le().u32(shots).u32(0x20001).u16(PtpCodes.FORMAT_JPEG).u16(0).u32(0).u32(0).u32(photo.size).u32(0).u32(0)
                .raw(name.toByteArray()).u32(0).bytes(),
        )
    }

    override fun carriesData(code: Int) = code == PtpCodes.CANON_EOS_SET_DEVICE_PROP_VALUE_EX

    override fun handle(c: PtpContainer, sent: ByteArray): Int {
        when (c.code) {
            PtpCodes.CANON_EOS_SET_REMOTE_MODE -> remoteMode = c.params[0]
            PtpCodes.CANON_EOS_SET_EVENT_MODE -> eventMode = c.params[0]
            PtpCodes.CANON_EOS_SET_REQUEST_OLC -> olc = c.params[0] != 0
            PtpCodes.CANON_EOS_MOVIE_SWITCH_ON -> movieSwitch = true
            PtpCodes.CANON_EOS_MOVIE_SWITCH_OFF -> movieSwitch = false
            PtpCodes.CANON_EOS_SET_DEVICE_PROP_VALUE_EX -> {
                check(sent.size == 12 && sent.le(0) == 12)
                val prop = sent.le(4)
                val value = sent.le(8)
                if (prop == 0xD1B8 && value != 0 && (refusesMovie || needsMovieSwitch && !movieSwitch)) return PtpCodes.RESPONSE_DEVICE_BUSY
                set(prop, value)
            }
            PtpCodes.CANON_EOS_GET_EVENT -> {
                if (first) for ((p, v) in props.toMap() + (0xD108 to focusMode)) set(p, v)
                first = false
                data(c, changes.fold(ByteArray(0)) { a, b -> a + b } + ByteArray(8))
                changes.clear()
            }
            PtpCodes.CANON_EOS_REMOTE_RELEASE -> {
                responseParams = listOf(if (focusWorks == false) 1 else 0)
                if (focusWorks != false) take()
            }
            PtpCodes.CANON_EOS_REMOTE_RELEASE_ON, PtpCodes.CANON_EOS_REMOTE_RELEASE_OFF -> {
                if (!hasHalfPress) return PtpCodes.RESPONSE_OPERATION_NOT_SUPPORTED
                button(c.params[0], c.code == PtpCodes.CANON_EOS_REMOTE_RELEASE_ON)
            }
            PtpCodes.CANON_EOS_GET_VIEWFINDER_DATA -> {
                val open = if (remoteMode == 0x15) 8 else 2
                if (props[0xD1B0] != open) return 0xA102
                liveServed++
                val head = Le().u32(24).u32(3).raw(byteArrayOf(-1, 0xD8.toByte(), -1) + ByteArray(13)).bytes()
                data(c, head + Le().u32(live.size + 8).u32(if (recording) 9 else 1).raw(live).bytes() + Le().u32(12).u32(7).u32(0).bytes())
            }
            PtpCodes.GET_OBJECT_INFO -> data(c, objectInfo("IMG_%04d.JPG".format(c.params[0]), photo.size))
            PtpCodes.GET_OBJECT -> data(c, photo)
            PtpCodes.GET_DEVICE_INFO -> data(c, deviceInfo("Canon Inc.", model))
        }
        return PtpCodes.RESPONSE_OK
    }

    private fun button(which: Int, down: Boolean) {
        pressed += "$which${if (down) "+" else "-"}"
        if (down) held += which else held -= which
        if (!down) return
        when (which) {
            1 -> focusWorks?.let { ok ->
                // Bit 0 (2 byte), bit 1 (7 byte ở phiên bản 17), rồi bit 8 (6 byte) là lấy nét.
                olc(0x103, ByteArray(9) + if (ok) byteArrayOf(0, 0, 0, 0, 1, 0) else byteArrayOf(0, 0, 0, 0, 2, 0))
            }
            2 -> if (1 in held && focusWorks != false) take()
            3 -> {
                olc(1, byteArrayOf(2, 0))
                olc(1, byteArrayOf(if (focusWorks == false) 3 else 4, 0))
                if (focusWorks != false) take()
            }
        }
    }
}
