package com.tetherlut.ptp

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Nút quay của các đời máy Sony khác nhau. */
enum class MovieButton { HOLD, TOGGLE }

/**
 * Máy Sony giả ở chế độ PC Remote: hiểu lệnh PTP thật và giữ trạng thái (nút đang nhấn, đang quay, ảnh chờ tải), dùng cho
 * cả bài thử của `:ptp` lẫn `:app`. Nó làm theo libgphoto2, chưa được so với máy thật.
 */
class FakeSonyCamera(private val photo: ByteArray, private val live: ByteArray) : FakePtpCamera() {
    var movieButton = MovieButton.HOLD
    var reportsMovieState = true
    var program = 0x0001
    var saveDestination = 0x11
    var focusMode = 2
    var focusResult = 2
    var priority: Int? = null

    /** Số lần liên tiếp máy ảnh báo bận khi bấm nút. */
    var busyButtons = 0

    /** Cứ hai lần hỏi khung hình thì một lần bị từ chối, như máy thật khi hỏi quá nhanh. */
    var refusesHalfOfLive = false

    /** Mọi lần nhấn, nhả: "D2C2=2". */
    val buttons: List<String> get() = synchronized(this) { pressed.toList() }
    var recording = false
        private set
    var liveServed = 0
        private set
    val held = mutableSetOf<Int>()

    private val pressed = mutableListOf<String>()
    private var waiting = 0
    private var shots = 0
    private var liveAsked = 0

    /** Người chụp bấm nút ngay trên thân máy. */
    @Synchronized
    fun pressOnBody() {
        waiting++
        shots++
    }

    @Synchronized
    fun pressMovieOnBody() {
        recording = !recording
    }

    override fun carriesData(code: Int) = code == PtpCodes.SONY_SET_CONTROL_A || code == PtpCodes.SONY_SET_CONTROL_B

    override fun handle(c: PtpContainer, sent: ByteArray): Int =
        if (carriesData(c.code)) control(c.code, c.params[0], sent.le(0, sent.size)) else answer(c)

    private fun control(code: Int, prop: Int, value: Int): Int {
        if (code == PtpCodes.SONY_SET_CONTROL_A) {
            if (prop == PtpCodes.SONY_PRIORITY_MODE) priority = value
            return PtpCodes.RESPONSE_OK
        }
        if (busyButtons > 0) {
            busyButtons--
            return PtpCodes.RESPONSE_DEVICE_BUSY
        }
        pressed += "%04X=%d".format(prop, value)
        val down = value == PtpCodes.SONY_BUTTON_DOWN
        if (down) held += prop else held -= prop
        when (prop) {
            PtpCodes.SONY_BUTTON_SHUTTER -> if (down && program < 0x8050 && PtpCodes.SONY_BUTTON_HALF_PRESS in held && focusResult != 3) {
                shots++
                if (saveDestination != 0x10) {
                    waiting++
                    events += PtpContainer(ContainerType.EVENT, PtpCodes.SONY_EVENT_OBJECT_ADDED, 0, listOf(PtpCodes.SONY_LIVE_OBJECT_HANDLE)).encode()
                }
            }
            PtpCodes.SONY_BUTTON_MOVIE -> when (movieButton) {
                MovieButton.HOLD -> recording = down
                MovieButton.TOGGLE -> if (down) recording = !recording
            }
        }
        return PtpCodes.RESPONSE_OK
    }

    private fun answer(c: PtpContainer): Int {
        val live = c.params.firstOrNull() == PtpCodes.SONY_LIVE_VIEW_HANDLE
        when (c.code) {
            PtpCodes.SONY_SDIO_GET_ALL_EXT_DEVICE_PROP_INFO -> data(c, props())
            PtpCodes.GET_OBJECT_INFO -> data(c, if (live) objectInfo("live.jpg", 0) else objectInfo("DSC%05d.JPG".format(shots), photo.size))
            PtpCodes.GET_OBJECT -> {
                if (live && refusesHalfOfLive && liveAsked++ % 2 == 0) return PtpCodes.RESPONSE_ACCESS_DENIED
                if (live) liveServed++ else waiting--
                data(c, if (live) livePacket() else photo)
            }
            PtpCodes.GET_DEVICE_INFO -> data(c, ByteArray(2))
        }
        return PtpCodes.RESPONSE_OK
    }

    /** Phần đầu 128 byte rồi tới JPEG rồi tới phần đuôi, trong phần đầu cố ý có FF D8 giả. */
    private fun livePacket(): ByteArray {
        val b = ByteBuffer.allocate(128 + live.size + 32).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(128).putInt(live.size)
        b.put(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()))
        b.position(128)
        b.put(live)
        return b.array()
    }

    private fun props(): ByteArray {
        val list = mutableListOf(
            Triple(PtpCodes.PROP_FOCUS_MODE, 4, focusMode),
            Triple(PtpCodes.PROP_EXPOSURE_PROGRAM, 6, program),
            Triple(PtpCodes.SONY_FOCUS_FOUND, 2, if (PtpCodes.SONY_BUTTON_HALF_PRESS in held) focusResult else 1),
            Triple(PtpCodes.SONY_BATTERY, 1, 64),
            Triple(PtpCodes.SONY_SAVE_DESTINATION, 4, saveDestination),
            Triple(PtpCodes.SONY_OBJECT_IN_MEMORY, 4, if (waiting > 0) 0x8000 + waiting else 0),
        )
        if (reportsMovieState) list += Triple(PtpCodes.SONY_MOVIE_STATE, 2, if (recording) 1 else 0)
        priority?.let { list += Triple(PtpCodes.SONY_PRIORITY_MODE, 2, it) }
        val o = Le().u64(list.size.toLong())
        for ((code, type, value) in list) {
            o.u16(code).u16(type).u8(1).u8(1)
            repeat(2) {
                when (type) {
                    1, 2 -> o.u8(value)
                    4 -> o.u16(value)
                    else -> o.u32(value)
                }
            }
            o.u8(0)
        }
        return o.bytes()
    }
}
