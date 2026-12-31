package com.tetherlut.edit.tablet

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TabletProtocolTest {

    @Test
    fun `encode writes type defaults and null share`() {
        val s = TabletSnapshot("s1", listOf(TabletItem("p:a", 5)), listOf("p:a"), null)
        val o = Json.parseToJsonElement(TabletProtocol.encode(s)).jsonObject
        assertEquals("state", o["type"]!!.jsonPrimitive.content)
        assertEquals("s1", o["sessionId"]!!.jsonPrimitive.content)
        val item = o["items"]!!.jsonArray[0].jsonObject
        assertEquals("p:a", item["key"]!!.jsonPrimitive.content)
        assertEquals(5L, item["v"]!!.jsonPrimitive.long)
        assertEquals(JsonNull, o["share"])
    }

    @Test
    fun `encode ready share uses lowercase state and writes defaults`() {
        val share = TabletShareView(ShareState.READY, shareId = "f1", total = 2, retentionDays = 7)
        val text = TabletProtocol.encode(TabletSnapshot("s1", share = share))
        assertTrue(text.contains("\"state\":\"ready\""), text)
        val sh = Json.parseToJsonElement(text).jsonObject["share"]!!.jsonObject
        assertEquals(0L, sh["copied"]!!.jsonPrimitive.long)
        assertEquals(JsonNull, sh["message"])
    }

    @Test
    fun `encode empty snapshot has null sessionId`() {
        val o = Json.parseToJsonElement(TabletProtocol.encode(TabletSnapshot())).jsonObject
        assertEquals(JsonNull, o["sessionId"])
        assertEquals(0, o["items"]!!.jsonArray.size)
    }

    @Test
    fun `decode the four message kinds`() {
        assertEquals(
            ClientMessage.Select("s", listOf("p:a", "c:b")),
            TabletProtocol.decode("""{"type":"select","sessionId":"s","keys":["p:a","c:b"]}"""),
        )
        assertEquals(ClientMessage.Take("s"), TabletProtocol.decode("""{"type":"take","sessionId":"s"}"""))
        assertEquals(ClientMessage.Done, TabletProtocol.decode("""{"type":"done"}"""))
        assertEquals(ClientMessage.Dismiss, TabletProtocol.decode("""{"type":"dismiss"}"""))
    }

    @Test
    fun `decode rejects bad input without throwing`() {
        assertNull(TabletProtocol.decode("""{"type":"select","sessionId":"s","keys":"p:a"}"""))
        assertNull(TabletProtocol.decode("""{"type":"select","sessionId":"s","keys":[1]}"""))
        assertNull(TabletProtocol.decode("""{"type":"select","keys":[]}"""))
        assertNull(TabletProtocol.decode("""{"type":"take","sessionId":5}"""))
        assertNull(TabletProtocol.decode("{"))
        assertNull(TabletProtocol.decode("[]"))
        assertNull(TabletProtocol.decode("""{"type":"hack"}"""))
        assertNull(TabletProtocol.decode("""{"type":5}"""))
        assertNull(TabletProtocol.decode("x".repeat(70_000)))
    }

    @Test
    fun `decode limits key count`() {
        fun select(n: Int) =
            """{"type":"select","sessionId":"s","keys":[${(1..n).joinToString(",") { "\"p:$it\"" }}]}"""
        assertTrue(TabletProtocol.decode(select(2_000)) is ClientMessage.Select)
        assertNull(TabletProtocol.decode(select(2_001)))
    }
}
