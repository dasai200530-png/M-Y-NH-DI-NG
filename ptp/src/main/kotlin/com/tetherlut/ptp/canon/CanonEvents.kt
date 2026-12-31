package com.tetherlut.ptp.canon

import com.tetherlut.ptp.PtpCodes
import com.tetherlut.ptp.jpegAt
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class CanonObjectAdded(
    val handle: Int,
    val storageId: Int,
    val format: Int,
    val size: Long,
    val fileName: String,
)

/** Máy ảnh báo kết quả lấy nét sau khi nhấn nửa nút. */
enum class CanonFocus { SETTLED, FAILED }

/** Mọi thứ app cần trong một lần hỏi GetEvent. */
data class CanonChanges(
    val added: List<CanonObjectAdded>,
    /** Thuộc tính vừa đổi (lần hỏi đầu tiên là toàn bộ). */
    val props: Map<Int, Long>,
    val focus: CanonFocus?,
    /** Trạng thái nút chụp của dòng EOS M; các dòng khác cũng báo nhưng app không dùng. */
    val button: Int?,
)

private const val RECORD_HEADER = 8

fun parseCanonEvents(data: ByteArray): List<CanonObjectAdded> = parseCanonChanges(data, 0).added

/**
 * Đọc dữ liệu GetEvent (0x9116) của Canon EOS: ảnh mới (0xC181, 0xC1A7), thuộc tính đổi (0xC189) và OLCInfo (0xC1A5, thứ
 * đang hiện trên màn hình nhỏ của máy ảnh, trong đó có kết quả lấy nét). Dừng ở bản ghi type 0, bản ghi size < 8 hoặc vượt
 * quá dữ liệu (không ném lỗi). [olcVersion] là 0xD199 đã biết từ lần trước.
 */
fun parseCanonChanges(data: ByteArray, olcVersion: Int): CanonChanges {
    val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
    val out = ArrayList<CanonObjectAdded>()
    val props = LinkedHashMap<Int, Long>()
    var focus: CanonFocus? = null
    var button: Int? = null
    var pos = 0
    while (pos + RECORD_HEADER <= data.size) {
        val size = buf.getInt(pos).toLong() and 0xFFFFFFFFL
        val type = buf.getInt(pos + 4)
        if (type == 0 || size < RECORD_HEADER || pos + size > data.size) break
        val end = pos + size.toInt()
        if (type == PtpCodes.CANON_EVENT_OBJECT_ADDED_EX || type == PtpCodes.CANON_EVENT_OBJECT_ADDED_EX64) {
            val is64 = type == PtpCodes.CANON_EVENT_OBJECT_ADDED_EX64
            val nameOffset = if (is64) 0x2C else 0x28
            if (size >= nameOffset) {
                val fileSize = if (is64) buf.getLong(pos + 0x1C) else buf.getInt(pos + 0x1C).toLong() and 0xFFFFFFFFL
                val nameStart = pos + nameOffset
                var nameEnd = nameStart
                while (nameEnd < end && data[nameEnd].toInt() != 0) nameEnd++
                out.add(
                    CanonObjectAdded(
                        handle = buf.getInt(pos + 0x08),
                        storageId = buf.getInt(pos + 0x0C),
                        format = buf.getShort(pos + 0x10).toInt() and 0xFFFF,
                        size = fileSize,
                        fileName = String(data, nameStart, nameEnd - nameStart, Charsets.US_ASCII),
                    ),
                )
            }
        }
        if (type == PtpCodes.CANON_EVENT_PROP_VALUE_CHANGED && size >= 12) {
            val prop = buf.getInt(pos + 8) and 0xFFFF
            val at = pos + 12
            if (prop == PtpCodes.CANON_PROP_FOCUS_INFO) {
                if (focusPointChosen(buf, at, end)) focus = focus ?: CanonFocus.SETTLED
            } else {
                props[prop] = when (end - at) {
                    0 -> 0L
                    1 -> data[at].toLong() and 0xFF
                    2, 3 -> buf.getShort(at).toLong() and 0xFFFF
                    else -> buf.getInt(at).toLong() and 0xFFFFFFFFL
                }
            }
        }
        if (type == PtpCodes.CANON_EVENT_OLC_INFO_CHANGED && size >= 16) {
            val version = props[PtpCodes.CANON_PROP_OLC_VERSION]?.toInt() ?: olcVersion
            readOlc(buf, pos + 12, end, version) { bit, at, length ->
                when (bit) {
                    OLC_BUTTON -> button = buf.getShort(at).toInt() and 0xFFFF
                    OLC_FOCUS -> {
                        // libgphoto2 nhận ra "không lấy được nét" bằng đúng chuỗi này.
                        val hex = (at until at + minOf(length, 6)).joinToString("") { "%02x".format(data[it]) }
                        focus = if ("0000200" in hex) CanonFocus.FAILED else focus ?: CanonFocus.SETTLED
                    }
                }
            }
        }
        pos = end
    }
    return CanonChanges(out, props, focus, button)
}

/** Danh sách vùng nét (0xD1D3) có vùng nào đang được chọn không, tức là máy ảnh đã lấy nét xong. */
private fun focusPointChosen(buf: ByteBuffer, at: Int, end: Int): Boolean {
    if (end - at < 20) return false
    val all = buf.getShort(at + 8).toInt() and 0xFFFF
    val used = buf.getShort(at + 10).toInt() and 0xFFFF
    val flags = at + 20 + all * 8
    if (used == 0 || used > all || flags + (all + 7) / 8 > end) return false
    return (0 until used).any { (buf.get(flags + it / 8).toInt() shr (it % 8)) and 1 == 1 }
}

private const val OLC_BUTTON = 0
private const val OLC_FOCUS = 8

/** Cỡ từng mục của OLCInfo theo phiên bản, bắt đầu từ phiên bản 7 (bảng của libgphoto2, một phần là đoán). */
private val OLC_SIZES = listOf(
    intArrayOf(2, 6, 5, 4, 4, 6, 7, 4, 6, 5, 5, 8, 1), // 7: 100D, 5D III, 6D
    intArrayOf(2, 6, 5, 4, 4, 6, 7, 4, 6, 7, 7, 8, 1), // 8: M10, 70D
    intArrayOf(2, 6, 5, 4, 4, 6, 7, 4, 6, 7, 7, 8, 1),
    intArrayOf(2, 6, 5, 4, 4, 6, 7, 4, 6, 7, 7, 8, 1),
    intArrayOf(2, 6, 5, 4, 4, 6, 8, 4, 6, 5, 5, 9, 8), // 11: 750D, 5Ds
    intArrayOf(2, 6, 5, 4, 4, 6, 8, 4, 6, 5, 5, 9, 1),
    intArrayOf(2, 6, 5, 4, 4, 6, 8, 4, 6, 5, 5, 9, 1),
    intArrayOf(2, 6, 5, 4, 4, 6, 8, 4, 6, 5, 5, 9, 1),
    intArrayOf(2, 7, 6, 4, 4, 6, 8, 4, 6, 5, 5, 9, 1),
    intArrayOf(2, 7, 6, 4, 4, 6, 8, 4, 6, 5, 5, 9, 1),
    intArrayOf(2, 7, 6, 6, 4, 6, 8, 4, 6, 5, 5, 9, 8), // 17: EOS R
    intArrayOf(2, 7, 9, 6, 4, 6, 8, 5, 7, 5, 5, 9, 8), // 18: M6 II
    intArrayOf(2, 7, 9, 7, 4, 6, 8, 5, 7, 5, 5, 9, 8), // 19: R5 C
    intArrayOf(2, 9, 9, 7, 4, 6, 8, 5, 7, 5, 5, 9, 8), // 20: R10
)

/** Bản ghi là mặt nạ 16 bit, 2 byte bỏ qua, rồi các mục có bit bật nằm liền nhau. */
private fun readOlc(buf: ByteBuffer, start: Int, end: Int, version: Int, item: (bit: Int, at: Int, length: Int) -> Unit) {
    if (version < 7) return
    val sizes = OLC_SIZES[minOf(version - 7, OLC_SIZES.size - 1)]
    val mask = buf.getShort(start).toInt()
    var at = start + 4
    for ((bit, length) in sizes.withIndex()) {
        if (mask shr bit and 1 == 0) continue
        if (at + length > end) return
        item(bit, at, length)
        at += length
    }
}

/** JPEG trong gói khung hình: các khối nối nhau (cỡ u32, loại u32, dữ liệu); loại 1, 9 và 11 là ảnh. */
fun canonLiveJpeg(data: ByteArray): ByteArray? {
    val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
    var pos = 0
    while (pos + RECORD_HEADER <= data.size) {
        val size = buf.getInt(pos).toLong() and 0xFFFFFFFFL
        if (size < RECORD_HEADER || pos + size > data.size) return null
        val end = pos + size.toInt()
        if (buf.getInt(pos + 4) in LIVE_IMAGE_TYPES && jpegAt(data, pos + RECORD_HEADER)) return data.copyOfRange(pos + RECORD_HEADER, end)
        pos = end
    }
    return null
}

private val LIVE_IMAGE_TYPES = setOf(1, 9, 11)
