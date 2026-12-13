package com.tetherlut.edit.tablet

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TabletHubTest {

    private val a = TabletItem("p:a", 1)
    private val b = TabletItem("p:b", 2)
    private val c = TabletItem("p:c", 3)

    private fun select(sid: String, vararg keys: String) =
        """{"type":"select","sessionId":"$sid","keys":[${keys.joinToString(",") { "\"$it\"" }}]}"""

    private fun take(sid: String) = """{"type":"take","sessionId":"$sid"}"""

    private class Fixture(
        val calls: MutableList<Pair<String, List<String>>> = mutableListOf(),
        var gate: CompletableDeferred<TabletShareResult> = CompletableDeferred(),
        var throwing: Boolean = false,
    )

    @Test
    fun `setGallery and select order and filtering`() = runTest {
        val hub = TabletHub(backgroundScope, { _, _ -> TabletShareResult.Failed("x") }, {})
        hub.setGallery("s1", listOf(a, b))
        assertEquals("s1", hub.snapshot.value.sessionId)
        assertEquals(2, hub.snapshot.value.items.size)
        assertEquals(emptyList<String>(), hub.snapshot.value.selected)
        assertNull(hub.snapshot.value.share)

        hub.onClientMessage(select("s1", "p:b", "p:a", "p:a", "p:z"))
        assertEquals(listOf("p:a", "p:b"), hub.snapshot.value.selected)
        hub.setGallery("s1", listOf(a))
        assertEquals(listOf("p:a"), hub.snapshot.value.selected)
        hub.onClientMessage(select("s0", "p:a"))
        hub.onClientMessage(select("s1"))
        assertEquals(emptyList<String>(), hub.snapshot.value.selected)
        hub.onClientMessage(select("s0", "p:a"))
        assertEquals(emptyList<String>(), hub.snapshot.value.selected)
    }

    @Test
    fun `take without selection does nothing`() = runTest {
        val f = Fixture()
        val hub = TabletHub(backgroundScope, { s, k -> f.calls.add(s to k); f.gate.await() }, {})
        hub.setGallery("s1", listOf(a))
        hub.onClientMessage(take("s1"))
        runCurrent()
        assertEquals(0, f.calls.size)
        assertNull(hub.snapshot.value.share)
    }

    @Test
    fun `take creates once then ready`() = runTest {
        val f = Fixture()
        val hub = TabletHub(backgroundScope, { s, k -> f.calls.add(s to k); f.gate.await() }, {})
        hub.setGallery("s1", listOf(a, b))
        hub.onClientMessage(select("s1", "p:a", "p:b"))
        hub.onClientMessage(take("s1"))
        runCurrent()
        assertEquals(ShareState.CREATING, hub.snapshot.value.share?.state)
        hub.onClientMessage(take("s1"))
        hub.onClientMessage(select("s1", "p:a"))
        runCurrent()
        assertEquals(listOf("s1" to listOf("p:a", "p:b")), f.calls)
        assertEquals(listOf("p:a", "p:b"), hub.snapshot.value.selected)

        f.gate.complete(TabletShareResult.Ready("f1", 2, 7))
        runCurrent()
        val share = hub.snapshot.value.share!!
        assertEquals(ShareState.READY, share.state)
        assertEquals("f1", share.shareId)
        assertEquals(2, share.total)
        assertEquals(7, share.retentionDays)

        hub.onClientMessage(select("s1", "p:a"))
        assertEquals(listOf("p:a", "p:b"), hub.snapshot.value.selected)
        hub.onClientMessage("""{"type":"dismiss"}""")
        assertEquals(ShareState.READY, hub.snapshot.value.share?.state)
        hub.onClientMessage("""{"type":"done"}""")
        assertNull(hub.snapshot.value.share)
        assertEquals(emptyList<String>(), hub.snapshot.value.selected)
    }

    @Test
    fun `session change while creating drops late result`() = runTest {
        val f = Fixture()
        val hub = TabletHub(backgroundScope, { s, k -> f.calls.add(s to k); f.gate.await() }, {})
        hub.setGallery("s1", listOf(a))
        hub.onClientMessage(select("s1", "p:a"))
        hub.onClientMessage(take("s1"))
        runCurrent()
        hub.setGallery("s2", listOf(c))
        assertEquals("s2", hub.snapshot.value.sessionId)
        assertEquals(emptyList<String>(), hub.snapshot.value.selected)
        assertNull(hub.snapshot.value.share)

        f.gate.complete(TabletShareResult.Ready("f1", 1, 7))
        runCurrent()
        assertNull(hub.snapshot.value.share)
    }

    @Test
    fun `late result of old take does not hit a newer take in same session`() = runTest {
        val gates = mutableListOf<CompletableDeferred<TabletShareResult>>()
        val hub = TabletHub(backgroundScope, { _, _ -> CompletableDeferred<TabletShareResult>().also { gates.add(it) }.await() }, {})
        hub.setGallery("s1", listOf(a))
        hub.onClientMessage(select("s1", "p:a"))
        hub.onClientMessage(take("s1"))
        runCurrent()
        hub.onClientMessage("""{"type":"done"}""")
        hub.onClientMessage(select("s1", "p:a"))
        hub.onClientMessage(take("s1"))
        runCurrent()
        gates[0].complete(TabletShareResult.Ready("old", 1, 7))
        runCurrent()
        assertEquals(ShareState.CREATING, hub.snapshot.value.share?.state)
        gates[1].complete(TabletShareResult.Ready("new", 1, 7))
        runCurrent()
        assertEquals("new", hub.snapshot.value.share?.shareId)
    }

    @Test
    fun `createShare throwing gives FAILED and take works again`() = runTest {
        val f = Fixture(throwing = true)
        val logs = mutableListOf<String>()
        val hub = TabletHub(backgroundScope, { s, k ->
            f.calls.add(s to k)
            if (f.throwing) throw IllegalStateException("secret-pin-123456") else f.gate.await()
        }, { logs.add(it) })
        hub.setGallery("s1", listOf(a))
        hub.onClientMessage(select("s1", "p:a"))
        hub.onClientMessage(take("s1"))
        runCurrent()
        val share = hub.snapshot.value.share!!
        assertEquals(ShareState.FAILED, share.state)
        assertEquals("Không tạo được mã QR, thử lại", share.message)
        assertEquals(true, logs.any { it.contains("IllegalStateException") })
        assertEquals(false, logs.any { it.contains("secret") })

        hub.onClientMessage("""{"type":"dismiss"}""")
        assertNull(hub.snapshot.value.share)
        assertEquals(listOf("p:a"), hub.snapshot.value.selected)
        hub.onClientMessage(take("s1"))
        runCurrent()
        assertEquals(2, f.calls.size)
    }

    @Test
    fun `Failed result gives FAILED with message`() = runTest {
        val hub = TabletHub(backgroundScope, { _, _ -> TabletShareResult.Failed("Không có mạng") }, {})
        hub.setGallery("s1", listOf(a))
        hub.onClientMessage(select("s1", "p:a"))
        hub.onClientMessage(take("s1"))
        runCurrent()
        assertEquals(ShareState.FAILED, hub.snapshot.value.share?.state)
        assertEquals("Không có mạng", hub.snapshot.value.share?.message)
    }

    @Test
    fun `progress only for matching ready share`() = runTest {
        val hub = TabletHub(backgroundScope, { _, _ -> TabletShareResult.Ready("f1", 2, 7) }, {})
        hub.setGallery("s1", listOf(a, b))
        hub.onClientMessage(select("s1", "p:a", "p:b"))
        hub.onClientMessage(take("s1"))
        runCurrent()
        hub.updateShareProgress("f1", 1, 2)
        assertEquals(1, hub.snapshot.value.share?.copied)
        hub.updateShareProgress("f9", 2, 2)
        assertEquals(1, hub.snapshot.value.share?.copied)
    }

    @Test
    fun `garbage message and identical gallery do not emit`() = runTest {
        val hub = TabletHub(backgroundScope, { _, _ -> TabletShareResult.Failed("x") }, {})
        hub.setGallery("s1", listOf(a))
        val seen = mutableListOf<TabletSnapshot>()
        backgroundScope.launch { hub.snapshot.collect { seen.add(it) } }
        runCurrent()
        val before = hub.snapshot.value
        hub.onClientMessage("rác")
        hub.setGallery("s1", listOf(TabletItem("p:a", 1)))
        runCurrent()
        assertEquals(before, hub.snapshot.value)
        assertEquals(1, seen.size)
        hub.setGallery("s1", listOf(TabletItem("p:a", 2)))
        runCurrent()
        assertEquals(2, seen.size)
    }
}
