package com.tetherlut.app.beauty

import com.tetherlut.edit.ai.AiConfig
import com.tetherlut.edit.ai.GeminiClient
import com.tetherlut.edit.ai.GeminiError
import com.tetherlut.edit.ai.GenerativeMode
import com.tetherlut.edit.ai.HttpResponse
import com.tetherlut.edit.ai.HttpTransport
import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class GeminiFillerTest {
    private class Fake(val replyBytes: ByteArray?) : HttpTransport {
        var calls = 0
        var body = ""
        var url = ""

        override suspend fun post(url: String, headers: Map<String, String>, body: String, timeoutMs: Int): HttpResponse {
            calls++
            this.url = url
            this.body = body
            val b64 = Base64.getEncoder().encodeToString(replyBytes ?: ByteArray(0))
            return HttpResponse(200, """{"candidates":[{"content":{"parts":[{"inlineData":{"mimeType":"image/png","data":"$b64"}}]}}]}""")
        }
    }

    private var sentMask: ByteArray? = null
    private var sentMaskSize: Pair<Int, Int>? = null
    private var sentImageSize: Pair<Int, Int>? = null

    private fun filler(
        transport: Fake,
        decoded: DecodedImage?,
        mode: GenerativeMode = GenerativeMode.REMOVE,
        key: String? = "K",
    ): GeminiFiller {
        var counted = 0
        val client = GeminiClient(transport, { key }, { counted++ })
        return GeminiFiller(
            client, AiConfig(imageModel = "img-model"), mode,
            encodePng = { _, w, h -> sentImageSize = w to h; byteArrayOf(1, 2, 3) },
            encodeMaskPng = { m, w, h -> sentMask = m.copyOf(); sentMaskSize = w to h; byteArrayOf(4, 5, 6) },
            decode = { decoded },
        )
    }

    private fun mask(n: Int) = ByteArray(n) { if (it % 3 == 0) 7 else 0 } // arbitrary non-zero values on purpose

    @Test fun `ket qua khac kich thuoc duoc co gian ve w nhan h`() = runBlocking {
        val t = Fake(byteArrayOf(9))
        val small = DecodedImage(IntArray(768 * 768) { 0xFF123456.toInt() }, 768, 768)
        val f = filler(t, small)
        assertEquals(1536, f.maxWorkSide)
        val out = f.fill(IntArray(1536 * 1536), 1536, 1536, mask(1536 * 1536))
        assertNotNull(out)
        assertEquals(1536 * 1536, out!!.size)
        assertEquals(0xFF123456.toInt(), out[1536 * 700 + 700])
        assertEquals(1536 to 1536, sentImageSize)
        assertEquals(1, t.calls)
        assertTrue(t.url.contains("img-model"))
    }

    @Test fun `mat na gui di chi co 0 va 255`() = runBlocking {
        val f = filler(Fake(byteArrayOf(9)), DecodedImage(IntArray(16) { -1 }, 4, 4))
        f.fill(IntArray(16), 4, 4, mask(16))
        val sent = sentMask!!
        assertEquals(16, sent.size)
        assertEquals(4 to 4, sentMaskSize)
        assertTrue(sent.all { it.toInt() == 0 || it.toInt() == -1 })
        assertEquals(-1, sent[0].toInt())
        assertEquals(0, sent[1].toInt())
    }

    @Test fun `cung kich thuoc thi giu nguyen diem anh`() = runBlocking {
        val px = IntArray(16) { 0xFF000000.toInt() or it }
        val out = filler(Fake(byteArrayOf(9)), DecodedImage(px, 4, 4)).fill(IntArray(16), 4, 4, mask(16))
        assertEquals(px.toList(), out!!.toList())
    }

    @Test fun `giai ma khong duoc thi nem BadResponse`() {
        val t = Fake(byteArrayOf(9))
        try {
            runBlocking { filler(t, null).fill(IntArray(16), 4, 4, mask(16)) }
            fail("phải ném")
        } catch (e: GeminiError.BadResponse) {
            assertEquals(1, t.calls)
        }
    }

    @Test fun `loi Gemini duoc nem len nguyen ven`() {
        try {
            runBlocking { filler(Fake(byteArrayOf(9)), null, key = null).fill(IntArray(16), 4, 4, mask(16)) }
            fail("phải ném")
        } catch (e: GeminiError.InvalidKey) {
            assertFalse(e.messageVi.isEmpty())
        }
    }

    @Test fun `loi nhac dung theo che do`() = runBlocking {
        val t = Fake(byteArrayOf(9))
        filler(t, DecodedImage(IntArray(16), 4, 4), GenerativeMode.SKY).fill(IntArray(16), 4, 4, mask(16))
        assertTrue(t.body.contains("blue sky"))
    }
}
