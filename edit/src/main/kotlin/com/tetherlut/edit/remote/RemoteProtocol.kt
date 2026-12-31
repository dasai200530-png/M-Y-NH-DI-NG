package com.tetherlut.edit.remote

import java.io.IOException
import java.nio.ByteBuffer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

@Serializable
enum class ShotKind { PHOTO, VIDEO }

/** Những gì máy chụp báo cho máy điều khiển. */
@Serializable
data class CamStatus(
    /** Camera đang chạy; false khi app bên máy chụp bị che hoặc chưa mở xong. */
    val ready: Boolean = false,
    val mode: ShotKind = ShotKind.PHOTO,
    val front: Boolean = false,
    val canFlip: Boolean = false,
    val zoom: Float = 1f,
    val minZoom: Float = 1f,
    val maxZoom: Float = 1f,
    val torch: Boolean = false,
    val hasTorch: Boolean = false,
    /** Đang lưu ảnh vừa bấm. */
    val busy: Boolean = false,
    val recording: Boolean = false,
    val recordedMs: Long = 0,
    /** Số giây còn lại của hẹn giờ; 0 = không hẹn. */
    val countdown: Int = 0,
    val battery: Int? = null,
    val freeBytes: Long? = null,
    /** Chụp bằng máy ảnh cắm vào máy quay, không phải camera điện thoại: chạm chỉ để lấy nét, khung hình xoay tay được. */
    val external: Boolean = false,
    val cameraBattery: Int? = null,
    /** Câu hướng dẫn cho cả hai máy (chưa cắm cáp, chưa có khung hình...); null khi mọi thứ ổn. */
    val note: String? = null,
)

/** Một ảnh hoặc clip vừa chụp, nằm ở máy chụp. */
@Serializable
data class ShotInfo(
    val id: String,
    val kind: ShotKind,
    val name: String,
    val bytes: Long,
    val takenAtMs: Long,
    val durationMs: Long = 0,
    /** Tệp chỉ có trong thẻ máy ảnh, không chép qua điện thoại được. */
    val onCard: Boolean = false,
)

/** Lệnh và tin báo giữa hai máy. Ảnh sống, ảnh xem nhanh và tệp đi bằng gói nhị phân riêng ([RemoteWire]). */
@Serializable
sealed interface RemoteMsg {
    @Serializable @SerialName("hello")
    data class Hello(val name: String, val version: Int = RemoteWire.VERSION) : RemoteMsg

    @Serializable @SerialName("ping")
    data object Ping : RemoteMsg

    // Máy điều khiển → máy chụp

    @Serializable @SerialName("shutter")
    data class Shutter(val timerS: Int = 0) : RemoteMsg

    /** Dừng quay hoặc bỏ hẹn giờ. */
    @Serializable @SerialName("stop")
    data object Stop : RemoteMsg

    @Serializable @SerialName("mode")
    data class SetMode(val mode: ShotKind) : RemoteMsg

    @Serializable @SerialName("flip")
    data object Flip : RemoteMsg

    @Serializable @SerialName("zoom")
    data class Zoom(val ratio: Float) : RemoteMsg

    /** Lấy nét tại điểm chạm, 0..1 trên khung hình đứng thẳng. */
    @Serializable @SerialName("focus")
    data class Focus(val x: Float, val y: Float) : RemoteMsg

    @Serializable @SerialName("torch")
    data class Torch(val on: Boolean) : RemoteMsg

    /** Đã hiện khung [id]: máy chụp được gửi khung tiếp theo. */
    @Serializable @SerialName("ack")
    data class FrameAck(val id: Int) : RemoteMsg

    /** Xin ảnh xem nhanh của một [ShotInfo]; trả bằng [Packet.Preview]. */
    @Serializable @SerialName("want")
    data class WantPreview(val shotId: String) : RemoteMsg

    /** Xin tệp gốc của một [ShotInfo]. */
    @Serializable @SerialName("fetch")
    data class Fetch(val shotId: String) : RemoteMsg

    // Máy chụp → máy điều khiển

    @Serializable @SerialName("status")
    data class Status(val status: CamStatus) : RemoteMsg

    @Serializable @SerialName("shot")
    data class Shot(val shot: ShotInfo) : RemoteMsg

    @Serializable @SerialName("file")
    data class FileStart(val shotId: String, val bytes: Long) : RemoteMsg

    /** Hết tệp; [ok] = false khi máy chụp không đọc được. */
    @Serializable @SerialName("fileEnd")
    data class FileEnd(val shotId: String, val ok: Boolean) : RemoteMsg

    @Serializable @SerialName("problem")
    data class Problem(val textVi: String) : RemoteMsg
}

/** Một gói trên đường truyền. */
sealed interface Packet {
    data class Control(val msg: RemoteMsg) : Packet
    class Frame(val id: Int, val jpeg: ByteArray) : Packet
    class Preview(val shotId: String, val jpeg: ByteArray) : Packet
    class Chunk(val bytes: ByteArray) : Packet
}

/** Đóng và mở gói: 1 byte loại rồi tới nội dung. */
object RemoteWire {
    const val VERSION = 1
    const val MAX_PACKET = 4 * 1024 * 1024

    private const val CONTROL: Byte = 1
    private const val FRAME: Byte = 2
    private const val PREVIEW: Byte = 3
    private const val CHUNK: Byte = 4

    /** Bản sau có thể thêm trường: bỏ qua trường lạ thay vì ngắt kết nối. */
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(p: Packet): ByteArray = when (p) {
        is Packet.Control -> tagged(CONTROL, json.encodeToString(RemoteMsg.serializer(), p.msg).toByteArray(Charsets.UTF_8))
        is Packet.Frame -> tagged(FRAME, ByteBuffer.allocate(4 + p.jpeg.size).putInt(p.id).put(p.jpeg).array())
        is Packet.Preview -> {
            val id = p.shotId.toByteArray(Charsets.UTF_8)
            require(id.size <= 255) { "shot id too long" }
            tagged(PREVIEW, ByteBuffer.allocate(1 + id.size + p.jpeg.size).put(id.size.toByte()).put(id).put(p.jpeg).array())
        }
        is Packet.Chunk -> tagged(CHUNK, p.bytes)
    }

    /** null = lệnh của bản app mới hơn, bỏ qua được. Gói hỏng → [IOException]. */
    fun decode(raw: ByteArray): Packet? {
        if (raw.isEmpty()) throw IOException("Gói rỗng")
        val b = ByteBuffer.wrap(raw, 1, raw.size - 1)
        fun rest() = ByteArray(b.remaining()).also { b.get(it) }
        return when (raw[0]) {
            CONTROL -> try {
                Packet.Control(json.decodeFromString(RemoteMsg.serializer(), String(rest(), Charsets.UTF_8)))
            } catch (e: SerializationException) {
                null
            }
            FRAME -> {
                if (b.remaining() < 4) throw IOException("Khung hình cụt")
                Packet.Frame(b.getInt(), rest())
            }
            PREVIEW -> {
                val n = if (b.hasRemaining()) b.get().toInt() and 0xFF else throw IOException("Gói cụt")
                if (b.remaining() < n) throw IOException("Gói cụt")
                val id = ByteArray(n).also { b.get(it) }
                Packet.Preview(String(id, Charsets.UTF_8), rest())
            }
            CHUNK -> Packet.Chunk(rest())
            else -> null
        }
    }

    private fun tagged(type: Byte, body: ByteArray): ByteArray = ByteArray(body.size + 1).also {
        it[0] = type
        body.copyInto(it, 1)
    }
}
