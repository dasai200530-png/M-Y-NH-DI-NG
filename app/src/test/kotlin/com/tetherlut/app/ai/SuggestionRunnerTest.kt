package com.tetherlut.app.ai

import com.tetherlut.edit.ai.AiConfig
import com.tetherlut.edit.ai.GeminiClient
import com.tetherlut.edit.ai.GeminiError
import com.tetherlut.edit.ai.HttpResponse
import com.tetherlut.edit.ai.HttpTransport
import com.tetherlut.edit.ai.LutChoice
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SuggestionRunnerTest {
    private lateinit var dir: File
    private lateinit var store: AiStore
    private val secret = FakeSecretStore("AIza-test-key")
    private val online = MutableStateFlow(true)
    private val luts = listOf(LutChoice("l1", "Vàng ấm", "Film"))
    private var calls = 0
    private var lastBody = ""
    private var reply: () -> HttpResponse = { ok() }
    private val jpeg = byteArrayOf(1, 2, 3, 4)
    private var thumbFile: File? = null

    private fun ok() = HttpResponse(
        200,
        """{"candidates":[{"content":{"parts":[{"text":"{\"options\":[{\"title\":\"A\",\"explanation\":\"x\",\"lut\":\"l1\",\"values\":{\"EXPOSURE\":10}}]}"}]}}]}""",
    )

    @Before fun setUp() {
        dir = Files.createTempDirectory("runner").toFile()
        store = AiStore(dir) { }
        store.setConfig(AiConfig(suggestModel = "my-model"))
    }

    @After fun tearDown() { dir.deleteRecursively() }

    private fun runner(): SuggestionRunner {
        val transport = HttpTransport { _, _, body, _ ->
            calls++
            lastBody = body
            reply()
        }
        val client = GeminiClient(transport, { secret.read() }, { })
        val gate = CloudGate(secret, store, online) { "2026-12-12" }
        return SuggestionRunner(gate, client, { store.config() }, { f -> thumbFile = f; jpeg })
    }

    private fun suggest() = runBlocking { runner().suggest(File("orig.jpg"), luts) }

    @Test fun successReturnsOptionsAndSendsThumbnail() {
        val r = suggest()
        assertTrue(r.isSuccess)
        assertEquals("A", r.getOrThrow().single().title)
        assertEquals("l1", r.getOrThrow().single().lutId)
        assertEquals(1, calls)
        assertEquals("orig.jpg", thumbFile?.name)
        assertTrue(lastBody.contains(Base64.getEncoder().encodeToString(jpeg)))
    }

    @Test fun noKeyFailsWithoutCallingClient() {
        secret.value = null
        val r = suggest()
        assertEquals(0, calls)
        assertEquals("Chưa nhập khóa API Gemini (Cài đặt → AI)", r.exceptionOrNull()?.message)
        assertEquals(null, thumbFile)
    }

    @Test fun offlineFailsWithoutCallingClient() {
        online.value = false
        val r = suggest()
        assertEquals(0, calls)
        assertEquals("Không có mạng", r.exceptionOrNull()?.message)
    }

    @Test fun geminiErrorKeepsMessageVi() {
        reply = { HttpResponse(429, "{}") }
        val e = suggest().exceptionOrNull()
        assertTrue(e is GeminiError.Quota)
        assertEquals(GeminiError.Quota().messageVi, e?.message)
    }

    @Test fun networkErrorKeepsMessageVi() {
        reply = { throw IOException("boom") }
        assertEquals(GeminiError.Network().messageVi, suggest().exceptionOrNull()?.message)
    }

    @Test fun unknownExceptionBecomesGenericWithoutDetail() {
        val gate = CloudGate(secret, store, online) { "2026-12-12" }
        val client = GeminiClient({ _, _, _, _ -> HttpResponse(200, "{}") }, { secret.read() }, { })
        val r = runBlocking { SuggestionRunner(gate, client, { store.config() }, { error("secret-detail AIza") }).suggest(File("x"), luts) }
        assertEquals(SuggestionRunner.GENERIC_ERROR, r.exceptionOrNull()?.message)
    }
}
