package com.tetherlut.edit.drive

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DriveApiTest {
    private val tok = "SECRET-TOKEN-123"

    private class Recorded(val req: DriveRequest, val body: String?)

    private class Fake(val responder: (Int, DriveRequest) -> DriveResponse) : DriveTransport {
        val calls = mutableListOf<Recorded>()
        override suspend fun execute(req: DriveRequest, timeoutMs: Int): DriveResponse {
            val text = req.body?.open?.invoke()?.readBytes()?.toString(Charsets.UTF_8)
            calls += Recorded(req, text)
            return responder(calls.size - 1, req)
        }
    }

    private fun ok(body: String, headers: Map<String, String> = emptyMap()) = DriveResponse(200, headers, body)
    private fun jpeg(bytes: String = "JPEGDATA") =
        DriveBody("image/jpeg", bytes.length.toLong()) { bytes.toByteArray().inputStream() }

    private fun api(fake: DriveTransport, refreshes: MutableList<Boolean> = mutableListOf()) =
        DriveApi(fake) { force -> refreshes += force; if (force) "REFRESHED-TOKEN" else tok }

    private fun obj(s: String?) = Json.parseToJsonElement(s!!) as JsonObject

    @Test
    fun createFolderRootAndChild() = runBlocking {
        val f = Fake { _, _ -> ok("""{"id":"r1"}""") }
        assertEquals("r1", api(f).createFolder("TetherLUT", null))
        val c = f.calls[0]
        assertEquals("POST", c.req.method)
        assertEquals("https://www.googleapis.com/drive/v3/files?fields=id", c.req.url)
        val j = obj(c.body)
        assertEquals("application/vnd.google-apps.folder", j["mimeType"]!!.jsonPrimitive.content)
        assertNull(j["parents"])
        api(f).createFolder("x", "p1")
        assertEquals("""["p1"]""", obj(f.calls[1].body)["parents"].toString())
    }

    @Test
    fun uploadNewIsTwoStepResumableWithCaseInsensitiveLocation() = runBlocking {
        val f = Fake { i, _ ->
            if (i == 0) ok("", mapOf("location" to "https://upload.example/session1")) else ok("""{"id":"f9"}""")
        }
        assertEquals("f9", api(f).uploadNew("a \"q\".jpg", "p1", jpeg()))
        val s1 = f.calls[0].req
        assertEquals("POST", s1.method)
        assertEquals("https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable&fields=id", s1.url)
        assertEquals("image/jpeg", s1.headers["X-Upload-Content-Type"])
        assertEquals("8", s1.headers["X-Upload-Content-Length"])
        val meta = obj(f.calls[0].body)
        assertEquals("a \"q\".jpg", meta["name"]!!.jsonPrimitive.content)
        assertEquals("""["p1"]""", meta["parents"].toString())
        val s2 = f.calls[1]
        assertEquals("PUT", s2.req.method)
        assertEquals("https://upload.example/session1", s2.req.url)
        assertEquals("JPEGDATA", s2.body)
        assertEquals("image/jpeg", s2.req.headers["Content-Type"])
    }

    @Test
    fun uploadNewWithoutLocationIsBadResponse() {
        val f = Fake { _, _ -> ok("") }
        assertFailsWith<DriveError.BadResponse> { runBlocking { api(f).uploadNew("a.jpg", "p", jpeg()) } }
    }

    @Test
    fun replaceContentPatchesThenPuts() = runBlocking {
        val f = Fake { i, _ -> if (i == 0) ok("", mapOf("Location" to "https://upload.example/s2")) else ok("{}") }
        api(f).replaceContent("f1", jpeg())
        assertEquals("PATCH", f.calls[0].req.method)
        assertEquals("https://www.googleapis.com/upload/drive/v3/files/f1?uploadType=resumable", f.calls[0].req.url)
        assertEquals("PUT", f.calls[1].req.method)
        assertEquals("https://upload.example/s2", f.calls[1].req.url)
    }

    @Test
    fun copyShareDelete() = runBlocking {
        val f = Fake { i, _ ->
            when (i) {
                0 -> ok("""{"id":"c1"}""")
                1 -> ok("{}")
                2 -> DriveResponse(204, emptyMap(), "")
                else -> DriveResponse(404, emptyMap(), "{}")
            }
        }
        val a = api(f)
        assertEquals("c1", a.copyInto("f1", "s1", "n.jpg"))
        assertEquals("https://www.googleapis.com/drive/v3/files/f1/copy?fields=id", f.calls[0].req.url)
        val m = obj(f.calls[0].body)
        assertEquals("n.jpg", m["name"]!!.jsonPrimitive.content)
        assertEquals("""["s1"]""", m["parents"].toString())
        a.shareAnyoneReader("s1")
        assertEquals("https://www.googleapis.com/drive/v3/files/s1/permissions", f.calls[1].req.url)
        assertEquals("""{"role":"reader","type":"anyone"}""", f.calls[1].body)
        a.delete("s1")
        assertEquals("DELETE", f.calls[2].req.method)
        a.delete("s1")
        assertEquals("https://drive.google.com/drive/folders/abc", a.folderLink("abc"))
    }

    @Test
    fun existsHandlesTrashedAndMissing() = runBlocking {
        val bodies = listOf(ok("""{"id":"a","trashed":false}"""), ok("""{"id":"a","trashed":true}"""), DriveResponse(404, emptyMap(), "{}"))
        val f = Fake { i, _ -> bodies[i] }
        val a = api(f)
        assertTrue(a.exists("a"))
        assertFalse(a.exists("a"))
        assertFalse(a.exists("a"))
        assertEquals("https://www.googleapis.com/drive/v3/files/a?fields=id,trashed", f.calls[0].req.url)
        assertEquals("GET", f.calls[0].req.method)
    }

    @Test
    fun tokenOnlyInAuthorizationHeader() = runBlocking {
        val f = Fake { i, _ -> if (i == 0) ok("", mapOf("Location" to "https://upload.example/s")) else ok("""{"id":"z"}""") }
        api(f).uploadNew("a.jpg", "p", jpeg())
        f.calls.forEach {
            assertEquals("Bearer $tok", it.req.headers["Authorization"])
            assertFalse(it.req.url.contains(tok))
            assertFalse(it.req.toString().contains(tok))
        }
        val e = DriveError.Rejected(400)
        assertFalse(e.toString().contains(tok))
        assertFalse((e.message ?: "").contains(tok))
    }

    @Test
    fun first401RefreshesOnceThenRetries() = runBlocking {
        val f = Fake { i, _ -> if (i == 0) DriveResponse(401, emptyMap(), "") else ok("""{"id":"r"}""") }
        val refreshes = mutableListOf<Boolean>()
        assertEquals("r", api(f, refreshes).createFolder("x", null))
        assertEquals(listOf(false, true), refreshes)
        assertEquals("Bearer REFRESHED-TOKEN", f.calls[1].req.headers["Authorization"])
    }

    @Test
    fun second401IsNeedsSignIn() {
        val f = Fake { _, _ -> DriveResponse(401, emptyMap(), "") }
        val refreshes = mutableListOf<Boolean>()
        assertFailsWith<DriveError.NeedsSignIn> { runBlocking { api(f, refreshes).createFolder("x", null) } }
        assertEquals(listOf(false, true), refreshes)
        assertEquals(2, f.calls.size)
    }

    @Test
    fun tokenSourceNeedsSignInPropagates() {
        val a = DriveApi(Fake { _, _ -> ok("{}") }) { throw DriveError.NeedsSignIn() }
        assertFailsWith<DriveError.NeedsSignIn> { runBlocking { a.createFolder("x", null) } }
    }

    private fun failWith(code: Int, body: String): DriveError {
        val f = Fake { _, _ -> DriveResponse(code, emptyMap(), body) }
        return assertFailsWith<DriveError> { runBlocking { api(f).createFolder("x", null) } }
    }

    @Test
    fun errorMapping() {
        fun reason(r: String) = """{"error":{"errors":[{"reason":"$r"}]}}"""
        assertTrue(failWith(403, reason("storageQuotaExceeded")) is DriveError.QuotaFull)
        assertTrue(failWith(403, reason("rateLimitExceeded")) is DriveError.RateLimited)
        assertTrue(failWith(403, reason("userRateLimitExceeded")) is DriveError.RateLimited)
        assertTrue(failWith(403, reason("dailyLimitExceeded")) is DriveError.RateLimited)
        assertTrue(failWith(403, reason("sharingRateLimitExceeded")) is DriveError.RateLimited)
        assertTrue(failWith(403, reason("dailyLimitExceeded")).retryable)
        assertTrue(failWith(429, "").let { it is DriveError.RateLimited && it.retryable })
        assertTrue(failWith(500, "").let { it is DriveError.Server && it.retryable })
        assertTrue(failWith(503, "x").let { it is DriveError.Server })
        assertTrue(failWith(404, "").let { it is DriveError.NotFound && !it.retryable })
        assertEquals(400, (failWith(400, "not json") as DriveError.Rejected).code)
        assertEquals(403, (failWith(403, "{}") as DriveError.Rejected).code)
        assertFalse(DriveError.QuotaFull().retryable)
        assertFalse(DriveError.NeedsSignIn().retryable)
        assertTrue(DriveError.Network().retryable)
    }

    @Test
    fun fileIdsArePercentEncodedAsUtf8() = runBlocking {
        val f = Fake { _, _ -> ok("""{"id":"x","trashed":false}""") }
        api(f).exists("a b/é+")
        assertEquals("https://www.googleapis.com/drive/v3/files/a%20b%2F%C3%A9%2B?fields=id,trashed", f.calls[0].req.url)
    }

    /** `URLEncoder.encode(String, Charset)` is API 33+; minSdk is 28 and lint does not cover this module. */
    @Test
    fun noApi33CharsetOverloadsOfUrlCodecsInMainSources() {
        val root = java.io.File("src/main/kotlin")
        assertTrue(root.isDirectory, "run from the :edit module directory")
        val bad = Regex("""URL(Encoder|Decoder)\s*\.\s*(encode|decode)\s*\([^)]*Charset""")
        val offenders = root.walkTopDown().filter { it.isFile && it.extension == "kt" }
            .filter { bad.containsMatchIn(it.readText()) }.map { it.name }.toList()
        assertEquals(emptyList(), offenders)
    }

    @Test
    fun ioExceptionIsNetworkWithoutMessage() {
        val f = Fake { _, _ -> throw IOException("boom $tok") }
        val e = assertFailsWith<DriveError.Network> { runBlocking { api(f).createFolder("x", null) } }
        assertFalse((e.message ?: "").contains(tok))
        assertTrue(e.retryable)
    }

    @Test
    fun malformedJsonOrMissingIdIsBadResponse() {
        for (body in listOf("{not json", "[]", "{}", """{"id":5}""", """{"id":""}""")) {
            val f = Fake { _, _ -> ok(body) }
            assertFailsWith<DriveError.BadResponse>(body) { runBlocking { api(f).createFolder("x", null) } }
        }
    }

    @Test
    fun errorMessagesAreVietnameseAndClean() {
        val all = listOf(
            DriveError.NeedsSignIn(), DriveError.Network(), DriveError.RateLimited(), DriveError.QuotaFull(),
            DriveError.NotFound(), DriveError.Server(), DriveError.BadResponse(), DriveError.Rejected(400),
        )
        all.forEach { assertTrue(it.messageVi.isNotBlank()); assertFalse(it.messageVi.contains("http")) }
    }
}
