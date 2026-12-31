package com.tetherlut.app.ai

import com.tetherlut.edit.ai.AiConfig
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class FakeSecretStore(var value: String? = null) : SecretStore {
    override fun read(): String? = value
    override fun write(value: String) { this.value = value }
    override fun clear() { value = null }
}

class CloudGateTest {
    private lateinit var dir: File
    private lateinit var store: AiStore
    private val secret = FakeSecretStore()
    private val online = MutableStateFlow(true)
    private var today = "2026-12-12"

    @Before fun setUp() {
        dir = Files.createTempDirectory("aigate").toFile()
        store = AiStore(dir) { }
        store.setConfig(AiConfig(monthlyLimit = 100))
    }

    @After fun tearDown() { dir.deleteRecursively() }

    private fun gate() = CloudGate(secret, store, online) { today }

    private fun useCalls(n: Int) = repeat(n) { store.recordCall(today) }

    @Test fun noKeyWinsEvenWhenOffline() {
        online.value = false
        assertEquals(GateResult.NoKey, gate().check())
        assertEquals("Chưa nhập khóa API Gemini (Cài đặt → AI)", gate().disabledReason())
    }

    @Test fun keyButOfflineIsOffline() {
        secret.write("k")
        online.value = false
        assertEquals(GateResult.Offline, gate().check())
        assertEquals("Không có mạng", gate().disabledReason())
    }

    @Test fun atLimitIsOverLimitButNotDisabled() {
        secret.write("k")
        useCalls(100)
        assertEquals(GateResult.OverLimit(100, 100), gate().check())
        assertNull(gate().disabledReason())
    }

    @Test fun belowLimitIsOk() {
        secret.write("k")
        useCalls(99)
        assertEquals(GateResult.Ok, gate().check())
        assertNull(gate().disabledReason())
    }

    @Test fun newMonthIsOkAgain() {
        secret.write("k")
        useCalls(100)
        today = "2027-01-01"
        assertEquals(GateResult.Ok, gate().check())
    }

    @Test fun blankKeyCountsAsNoKey() {
        secret.write("  ")
        assertEquals(GateResult.NoKey, gate().check())
    }
}
