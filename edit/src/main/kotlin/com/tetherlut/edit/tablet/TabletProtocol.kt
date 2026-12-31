package com.tetherlut.edit.tablet

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Một ảnh/ảnh ghép đã Lưu hiện trên máy tính bảng; [v] = `saved.savedAtMs` (đổi khi Lưu lại). */
@Serializable
data class TabletItem(val key: String, val v: Long)

@Serializable
enum class ShareState {
    @SerialName("creating") CREATING,
    @SerialName("ready") READY,
    @SerialName("failed") FAILED,
}

@Serializable
data class TabletShareView(
    val state: ShareState,
    val shareId: String? = null,
    val copied: Int = 0,
    val total: Int = 0,
    val retentionDays: Int = 0,
    val message: String? = null,
)

@Serializable
data class TabletSnapshot(
    val sessionId: String? = null,
    val items: List<TabletItem> = emptyList(),
    val selected: List<String> = emptyList(),
    val share: TabletShareView? = null,
)

/** Thông điệp từ máy tính bảng gửi lên điện thoại. */
sealed interface ClientMessage {
    data class Select(val sessionId: String, val keys: List<String>) : ClientMessage
    data class Take(val sessionId: String) : ClientMessage
    data object Done : ClientMessage
    data object Dismiss : ClientMessage
}

object TabletProtocol {
    const val MAX_TEXT_CHARS = 65_536
    const val MAX_KEYS = 2_000

    private val json = Json {
        encodeDefaults = true
        explicitNulls = true
        ignoreUnknownKeys = true
    }

    fun encode(s: TabletSnapshot): String {
        val body = json.encodeToJsonElement(TabletSnapshot.serializer(), s) as JsonObject
        val obj = buildJsonObject {
            put("type", "state")
            for ((k, v) in body) put(k, v)
        }
        return json.encodeToString(JsonObject.serializer(), obj)
    }

    /** JSON hỏng, sai kiểu, `type` lạ hoặc quá lớn → null; không bao giờ ném. */
    fun decode(text: String): ClientMessage? {
        if (text.length > MAX_TEXT_CHARS) return null
        return try {
            val obj = json.parseToJsonElement(text) as? JsonObject ?: return null
            when (str(obj["type"])) {
                "select" -> {
                    val sid = str(obj["sessionId"]) ?: return null
                    val arr = obj["keys"] as? JsonArray ?: return null
                    if (arr.size > MAX_KEYS) return null
                    val keys = arr.map { str(it) ?: return null }
                    ClientMessage.Select(sid, keys)
                }
                "take" -> ClientMessage.Take(str(obj["sessionId"]) ?: return null)
                "done" -> ClientMessage.Done
                "dismiss" -> ClientMessage.Dismiss
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun str(e: JsonElement?): String? {
        val p = e as? JsonPrimitive ?: return null
        return if (p.isString) p.content else null
    }
}
