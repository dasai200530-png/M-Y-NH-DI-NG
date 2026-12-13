package com.tetherlut.edit.ai

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

private const val KEY = "SECRET-KEY-123456"

private class FakeTransport(
    /** Returns either a ready HttpResponse or a String body (sent as HTTP 200). */
    private val respond: (String) -> Any = { HttpResponse(200, "{}") },
    private val throwable: Throwable? = null,
) : HttpTransport {
    var url: String? = null
    var headers: Map<String, String> = emptyMap()
    var body: String? = null
    var timeoutMs: Int = 0
    var calls = 0

    override suspend fun post(url: String, headers: Map<String, String>, body: String, timeoutMs: Int): HttpResponse {
        calls++
        this.url = url
        this.headers = headers
        this.body = body
        this.timeoutMs = timeoutMs
        throwable?.let { throw it }
        return when (val r = respond(body)) {
            is HttpResponse -> r
            else -> HttpResponse(200, r as String)
        }
    }
}

private fun textResponse(text: String, finish: String? = null): String {
    val fr = if (finish != null) ""","finishReason":"$finish"""" else ""
    val esc = JsonPrimitive(text).toString()
    return """{"candidates":[{"content":{"parts":[{"text":$esc}]}$fr}]}"""
}

private fun imageResponse(bytes: ByteArray): String {
    val b64 = Base64.getEncoder().encodeToString(bytes)
    return """{"candidates":[{"content":{"parts":[{"text":"ok"},{"inlineData":{"mimeType":"image/png","data":"$b64"}}]}}]}"""
}

class GeminiClientTest {
    private val jpeg = byteArrayOf(1, 2, 3, 4, 5, 6, 7)
    private val errors = mutableListOf<GeminiError>()

    private fun client(t: FakeTransport, key: String? = KEY, sent: () -> Unit = {}) =
        GeminiClient(t, { key }, sent)

    private suspend fun capture(block: suspend () -> Unit): GeminiError {
        val e = assertFailsWith<GeminiError> { block() }
        errors += e
        return e
    }

    @Test
    fun generateJsonBuildsRequest() = runTest {
        val t = FakeTransport({ textResponse("""{"a":1}""") })
        val out = client(t).generateJson("gemini-2.5-flash", "hello", jpeg)
        assertEquals("""{"a":1}""", out)
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
            t.url,
        )
        assertEquals(KEY, t.headers["x-goog-api-key"])
        assertEquals("application/json", t.headers["Content-Type"])
        assertFalse(t.url!!.contains(KEY))
        assertEquals(60_000, t.timeoutMs)
        val root = Json.parseToJsonElement(t.body!!).jsonObject
        val parts = root["contents"]!!.jsonArray[0].jsonObject["parts"]!!.jsonArray
        assertEquals(2, parts.size)
        assertEquals("hello", parts[0].jsonObject["text"]!!.jsonPrimitive.content)
        val inline = parts[1].jsonObject["inlineData"]!!.jsonObject
        assertEquals("image/jpeg", inline["mimeType"]!!.jsonPrimitive.content)
        val data = inline["data"]!!.jsonPrimitive.content
        assertFalse(data.contains("\n"))
        assertContentEquals(jpeg, Base64.getDecoder().decode(data))
        val cfg = root["generationConfig"]!!.jsonObject
        assertEquals("application/json", cfg["responseMimeType"]!!.jsonPrimitive.content)
        assertEquals(0.4, cfg["temperature"]!!.jsonPrimitive.double, 1e-6)
    }

    @Test
    fun generateJsonStripsCodeFenceAndJoinsTextParts() = runTest {
        val t = FakeTransport({
            """{"candidates":[{"content":{"parts":[{"text":"```json\n{\"a\":"},{"text":"1}\n```"}]}}]}"""
        })
        assertEquals("""{"a":1}""", client(t).generateJson("m", "p", jpeg))
    }

    @Test
    fun editImageBuildsRequestAndReturnsFirstImage() = runTest {
        val png = byteArrayOf(9, 8, 7, 6)
        val t = FakeTransport({ imageResponse(png) })
        val img = byteArrayOf(1, 1)
        val mask = byteArrayOf(2, 2, 2)
        val out = client(t).editImage("gemini-2.5-flash-image", "edit", img, "image/jpeg", mask)
        assertContentEquals(png, out)
        assertEquals(120_000, t.timeoutMs)
        assertTrue(t.url!!.endsWith("/models/gemini-2.5-flash-image:generateContent"))
        val root = Json.parseToJsonElement(t.body!!).jsonObject
        val parts = root["contents"]!!.jsonArray[0].jsonObject["parts"]!!.jsonArray
        assertEquals(3, parts.size)
        assertEquals("edit", parts[0].jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("image/jpeg", parts[1].jsonObject["inlineData"]!!.jsonObject["mimeType"]!!.jsonPrimitive.content)
        assertEquals("image/png", parts[2].jsonObject["inlineData"]!!.jsonObject["mimeType"]!!.jsonPrimitive.content)
        assertContentEquals(mask, Base64.getDecoder().decode(parts[2].jsonObject["inlineData"]!!.jsonObject["data"]!!.jsonPrimitive.content))
        val mods = root["generationConfig"]!!.jsonObject["responseModalities"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertEquals(listOf("TEXT", "IMAGE"), mods)
    }

    @Test
    fun editImageDecodesLineWrappedBase64() = runTest {
        val png = ByteArray(100) { it.toByte() }
        val wrapped = Base64.getMimeEncoder().encodeToString(png).replace("\r\n", "\\n")
        val t = FakeTransport({
            """{"candidates":[{"content":{"parts":[{"inlineData":{"mimeType":"image/png","data":"$wrapped"}}]}}]}"""
        })
        assertContentEquals(png, client(t).editImage("m", "p", jpeg, "image/jpeg", jpeg))
    }

    @Test
    fun editImageWithoutImageIsBadResponse() = runTest {
        val t = FakeTransport({ textResponse("only text") })
        val e = capture { client(t).editImage("m", "p", jpeg, "image/jpeg", jpeg) }
        assertIs<GeminiError.BadResponse>(e)
    }

    @Test
    fun editImageMalformedBase64IsBadResponse() = runTest {
        val t = FakeTransport({
            """{"candidates":[{"content":{"parts":[{"inlineData":{"mimeType":"image/png","data":"!!!not base64@@"}}]}}]}"""
        })
        val e = capture { client(t).editImage("m", "p", jpeg, "image/jpeg", jpeg) }
        assertIs<GeminiError.BadResponse>(e)
    }

    @Test
    fun wrongShapeResponsesAreBadResponseNotRawExceptions() = runTest {
        fun parts(p: String) = """{"candidates":[{"content":{"parts":$p}}]}"""
        val bodies = listOf(
            parts("""["oops"]"""),
            parts("""[{"inlineData":"oops"}]"""),
            parts("""[{"text":{"a":1}}]"""),
            parts("""[{"inlineData":{"data":[1,2]}}]"""),
            parts("""[{"inlineData":{"data":{"a":1}}}]"""),
            """{"candidates":{"a":1}}""",
            """{"candidates":["x"]}""",
            """{"candidates":[{"content":"x"}]}""",
            """{"candidates":[{"content":{"parts":"x"}}]}""",
            """{"candidates":[{"content":{"parts":[]},"finishReason":{"a":1}}]}""",
            """{"promptFeedback":"x"}""",
            "[1,2]",
        )
        for (b in bodies) {
            val t = FakeTransport({ b })
            assertIs<GeminiError.BadResponse>(capture { client(t).generateJson("m", "p", jpeg) }, b)
            assertIs<GeminiError.BadResponse>(capture { client(t).editImage("m", "p", jpeg, "image/jpeg", jpeg) }, b)
        }
    }

    @Test
    fun missingCandidatesIsBadResponse() = runTest {
        val t = FakeTransport({ "{}" })
        assertIs<GeminiError.BadResponse>(capture { client(t).generateJson("m", "p", jpeg) })
    }

    @Test
    fun brokenJsonIsBadResponse() = runTest {
        val t = FakeTransport({ "not json {" })
        val e = capture { client(t).generateJson("m", "p", jpeg) }
        assertIs<GeminiError.BadResponse>(e)
        assertEquals("Phản hồi Gemini không đọc được", e.messageVi)
    }

    @Test
    fun blockReasonInPromptFeedbackIsBlocked() = runTest {
        val t = FakeTransport({ """{"promptFeedback":{"blockReason":"SAFETY"}}""" })
        val e = capture { client(t).generateJson("m", "p", jpeg) }
        assertIs<GeminiError.Blocked>(e)
        assertEquals("Gemini từ chối xử lý ảnh này (SAFETY)", e.messageVi)
    }

    @Test
    fun blockingFinishReasonsAreBlocked() = runTest {
        for (r in listOf("SAFETY", "PROHIBITED_CONTENT", "IMAGE_SAFETY", "BLOCKLIST", "RECITATION")) {
            val t = FakeTransport({ textResponse("x", r) })
            val e = capture { client(t).generateJson("m", "p", jpeg) }
            assertIs<GeminiError.Blocked>(e)
            assertTrue(e.messageVi.contains(r))
        }
    }

    @Test
    fun httpCodeMapping() = runTest {
        val invalid400 = """{"error":{"code":400,"message":"API key not valid","details":[{"reason":"API_KEY_INVALID"}]}}"""
        val cases: List<Pair<HttpResponse, (GeminiError) -> Unit>> = listOf(
            HttpResponse(400, invalid400) to { e -> assertIs<GeminiError.InvalidKey>(e) },
            HttpResponse(401, "{}") to { e -> assertIs<GeminiError.InvalidKey>(e) },
            HttpResponse(403, "{}") to { e -> assertIs<GeminiError.InvalidKey>(e) },
            HttpResponse(429, "{}") to { e -> assertIs<GeminiError.Quota>(e); kotlin.test.assertFalse(e.needsBilling) },
            HttpResponse(429, """{"error":{"message":"Quota exceeded, limit: 0, model: x"}}""") to { e ->
                assertIs<GeminiError.Quota>(e)
                kotlin.test.assertTrue(e.needsBilling)
            },
            HttpResponse(404, "{}") to { e -> assertIs<GeminiError.ModelUnavailable>(e) },
            HttpResponse(500, "{}") to { e -> assertEquals("Máy chủ Gemini lỗi (500)", e.messageVi) },
            HttpResponse(503, "{}") to { e -> assertIs<GeminiError.Server>(e) },
            HttpResponse(400, """{"error":{"message":"other"}}""") to { e -> assertIs<GeminiError.BadResponse>(e) },
        )
        for ((resp, check) in cases) {
            val t = FakeTransport({ resp })
            check(capture { client(t).generateJson("m", "p", jpeg) })
        }
    }

    @Test
    fun ioExceptionIsNetworkAndCountedOnce() = runTest {
        var sent = 0
        val t = FakeTransport(throwable = IOException("boom $KEY"))
        val e = capture { client(t) { sent++ }.generateJson("m", "p", jpeg) }
        assertIs<GeminiError.Network>(e)
        assertEquals("Không kết nối được Gemini – kiểm tra mạng", e.messageVi)
        assertEquals(1, sent)
        assertEquals(1, t.calls)
    }

    @Test
    fun nonIoTransportExceptionIsMessageFreeNetworkError() = runTest {
        val t = FakeTransport(throwable = IllegalArgumentException("Unexpected char in header value: $KEY secret"))
        val e = capture { client(t).generateJson("m", "p", jpeg) }
        assertIs<GeminiError.Network>(e)
        assertFalse(e.toString().contains("secret", ignoreCase = true))
        assertFalse(e.messageVi.contains("secret", ignoreCase = true))
        assertFalse(e.toString().contains(KEY))
        assertEquals(null, e.cause)
    }

    @Test
    fun apiKeyFormatAcceptsNormalKeyAndRejectsBadChars() {
        assertEquals("AIzaSy-abc_123", ApiKeyFormat.normalize("  AIzaSy-abc_123 \n"))
        assertEquals(null, ApiKeyFormat.normalize("AIza abc"))
        assertEquals(null, ApiKeyFormat.normalize("AIza​abc"))
        assertEquals(null, ApiKeyFormat.normalize("AIza\u0007abc"))
        assertEquals(null, ApiKeyFormat.normalize("AIzaé"))
        assertEquals(null, ApiKeyFormat.normalize("   "))
    }

    @Test
    fun missingKeyDoesNotCallTransportNorCount() = runTest {
        for (key in listOf(null, "", "   ")) {
            var sent = 0
            val t = FakeTransport()
            val e = capture { client(t, key) { sent++ }.generateJson("m", "p", jpeg) }
            assertIs<GeminiError.InvalidKey>(e)
            assertEquals(0, t.calls)
            assertEquals(0, sent)
        }
    }

    @Test
    fun onRequestSentOncePerCallEvenOnError() = runTest {
        var sent = 0
        val ok = FakeTransport({ textResponse("x") })
        client(ok) { sent++ }.generateJson("m", "p", jpeg)
        assertEquals(1, sent)
        val bad = FakeTransport({ "garbage" })
        capture { client(bad) { sent++ }.generateJson("m", "p", jpeg) }
        assertEquals(2, sent)
        val quota = FakeTransport({ HttpResponse(429, "{}") })
        capture { client(quota) { sent++ }.generateJson("m", "p", jpeg) }
        assertEquals(3, sent)
    }

    @Test
    fun neverRetries() = runTest {
        val t = FakeTransport({ HttpResponse(503, "{}") })
        capture { client(t).generateJson("m", "p", jpeg) }
        assertEquals(1, t.calls)
    }

    @Test
    fun noErrorMessageContainsKey() = runTest {
        // Server echoes the key in its error body; it must not leak into any message.
        val echo = """{"error":{"message":"bad key $KEY","details":[{"reason":"API_KEY_INVALID"}]}}"""
        for (resp in listOf(HttpResponse(400, echo), HttpResponse(500, echo), HttpResponse(200, "echo $KEY {"))) {
            val t = FakeTransport({ resp })
            capture { client(t).generateJson("m", "p", jpeg) }
        }
        capture { client(FakeTransport(throwable = IOException(KEY))).generateJson("m", "p", jpeg) }
        capture { client(FakeTransport({ """{"promptFeedback":{"blockReason":"SAFETY"}}""" })).generateJson("m", "p", jpeg) }
        assertTrue(errors.isNotEmpty())
        for (e in errors) {
            assertFalse(e.message.orEmpty().contains(KEY), "message leaks key: ${e.message}")
            assertFalse(e.messageVi.contains(KEY))
            assertFalse(e.toString().contains(KEY))
            assertFalse((e as? GeminiError.BadResponse)?.detail.orEmpty().contains(KEY))
        }
    }
}
