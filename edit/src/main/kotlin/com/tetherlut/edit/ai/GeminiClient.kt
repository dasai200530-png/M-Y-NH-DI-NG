package com.tetherlut.edit.ai

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.coroutines.cancellation.CancellationException
import java.util.Base64

/**
 * Minimal Gemini REST client. The API key goes only in the `x-goog-api-key` header; it is never put in the
 * URL, in an exception message or in a log. Calls are never retried here.
 * [onRequestSent] runs right before each transport call, so a request that then fails is still counted.
 */
class GeminiClient(
    private val transport: HttpTransport,
    private val apiKey: () -> String?,
    private val onRequestSent: () -> Unit,
) {
    /** Thử khóa và model bằng một câu chữ ngắn (không gửi ảnh). Ném [GeminiError] nếu không dùng được. */
    suspend fun ping(model: String) {
        val body = buildJsonObject {
            putJsonArray("contents") {
                add(buildJsonObject {
                    putJsonArray("parts") { add(textPart("Reply with OK.")) }
                })
            }
        }
        call(model, body, SUGGEST_TIMEOUT_MS)
    }

    suspend fun generateJson(model: String, prompt: String, jpeg: ByteArray): String {
        val body = buildJsonObject {
            putJsonArray("contents") {
                add(buildJsonObject {
                    putJsonArray("parts") {
                        add(textPart(prompt))
                        add(inlinePart("image/jpeg", jpeg))
                    }
                })
            }
            putJsonObject("generationConfig") {
                put("responseMimeType", "application/json")
                put("temperature", 0.4)
            }
        }
        val parts = call(model, body, SUGGEST_TIMEOUT_MS)
        val text = parts.mapNotNull { (it as? JsonObject)?.get("text").asStringOrNull() }.joinToString("")
        if (text.isBlank()) throw GeminiError.BadResponse("no text")
        return stripFence(text)
    }

    suspend fun editImage(model: String, prompt: String, image: ByteArray, imageMime: String, mask: ByteArray): ByteArray {
        val body = buildJsonObject {
            putJsonArray("contents") {
                add(buildJsonObject {
                    putJsonArray("parts") {
                        add(textPart(prompt))
                        add(inlinePart(imageMime, image))
                        add(inlinePart("image/png", mask))
                    }
                })
            }
            putJsonObject("generationConfig") {
                putJsonArray("responseModalities") {
                    add(JsonPrimitive("TEXT"))
                    add(JsonPrimitive("IMAGE"))
                }
            }
        }
        val parts = call(model, body, IMAGE_TIMEOUT_MS)
        val data = parts.firstNotNullOfOrNull {
            ((it as? JsonObject)?.get("inlineData") as? JsonObject)?.get("data").asStringOrNull()
        } ?: throw GeminiError.BadResponse("no image")
        val bytes = try {
            Base64.getDecoder().decode(data.filterNot { it.isWhitespace() })
        } catch (e: IllegalArgumentException) {
            throw GeminiError.BadResponse("bad base64")
        }
        if (bytes.isEmpty()) throw GeminiError.BadResponse("empty image")
        return bytes
    }

    /** Sends the request and returns `candidates[0].content.parts`; throws [GeminiError] for anything else. */
    private suspend fun call(model: String, body: JsonObject, timeoutMs: Int): JsonArray {
        val key = apiKey()?.trim()
        if (key.isNullOrEmpty()) throw GeminiError.InvalidKey()
        val url = "$BASE_URL/$model:generateContent"
        val headers = mapOf("x-goog-api-key" to key, "Content-Type" to "application/json")
        onRequestSent()
        val resp = try {
            transport.post(url, headers, body.toString(), timeoutMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Any transport failure (IOException, or e.g. IllegalArgumentException for a bad header value) maps to a
            // message-free error: the exception text may echo the header value, i.e. the key.
            throw GeminiError.Network()
        }
        when (resp.code) {
            in 200..299 -> Unit
            401, 403 -> throw GeminiError.InvalidKey()
            400 -> throw if (resp.body.contains("API_KEY_INVALID")) GeminiError.InvalidKey() else GeminiError.BadResponse("HTTP 400")
            404 -> throw GeminiError.ModelUnavailable(model)
            429 -> throw GeminiError.Quota(needsBilling = ZERO_LIMIT.containsMatchIn(resp.body))
            in 500..599 -> throw GeminiError.Server(resp.code)
            else -> throw GeminiError.BadResponse("HTTP ${resp.code}")
        }
        val root = parseObject(resp.body)
        val blockReason = root["promptFeedback"].asObjectOrNull()?.get("blockReason").asStringOrNull()
        if (blockReason != null) throw GeminiError.Blocked(blockReason)
        val candidate = (root["candidates"] as? JsonArray)?.firstOrNull().asObjectOrNull()
            ?: throw GeminiError.BadResponse("no candidates")
        val finish = candidate["finishReason"].asStringOrNull()
        if (finish != null && finish in BLOCKING_FINISH) throw GeminiError.Blocked(finish)
        return candidate["content"].asObjectOrNull()?.get("parts") as? JsonArray
            ?: throw GeminiError.BadResponse("no parts")
    }

    private fun parseObject(text: String): JsonObject {
        val el = try {
            Json.parseToJsonElement(text)
        } catch (e: SerializationException) {
            throw GeminiError.BadResponse("not json")
        } catch (e: IllegalArgumentException) {
            throw GeminiError.BadResponse("not json")
        }
        return el as? JsonObject ?: throw GeminiError.BadResponse("not an object")
    }

    private fun JsonElement?.asObjectOrNull(): JsonObject? = this as? JsonObject
    private fun JsonElement?.asStringOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull

    private fun textPart(text: String) = buildJsonObject { put("text", text) }

    private fun inlinePart(mime: String, data: ByteArray) = buildJsonObject {
        putJsonObject("inlineData") {
            put("mimeType", mime)
            put("data", Base64.getEncoder().encodeToString(data))
        }
    }

    private fun stripFence(text: String): String {
        var t = text.trim()
        if (t.startsWith("```")) {
            t = t.substringAfter('\n', "").trim()
            if (t.endsWith("```")) t = t.removeSuffix("```").trim()
        }
        return t
    }

    companion object {
        const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"

        /** Thông báo 429 của Google khi model không có hạn mức miễn phí ("limit: 0"). */
        private val ZERO_LIMIT = Regex("""limit:\s*0\b""")
        const val SUGGEST_TIMEOUT_MS = 60_000
        const val IMAGE_TIMEOUT_MS = 120_000
        private val BLOCKING_FINISH = setOf("SAFETY", "PROHIBITED_CONTENT", "IMAGE_SAFETY", "BLOCKLIST", "RECITATION")
    }
}
