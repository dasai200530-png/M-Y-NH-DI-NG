package com.tetherlut.app.tablet

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TabletSettingsTest {
    private lateinit var dir: File
    private lateinit var file: File

    @Before fun setUp() {
        dir = Files.createTempDirectory("tabset").toFile()
        file = File(dir, "tablet/settings.json")
    }

    @After fun tearDown() { dir.deleteRecursively() }

    private fun store() = TabletSettingsStore(file) {}

    @Test fun `khu hoi`() {
        store().update { it.copy(hideFlagged = false, wifiSsid = "Quán Cà Phê") }
        val s = store()
        assertEquals(TabletSettings(), s.flow.value)
        s.ensureLoaded()
        assertEquals(TabletSettings(hideFlagged = false, wifiSsid = "Quán Cà Phê"), s.flow.value)
    }

    @Test fun `ssid bo khoang trang hai dau`() {
        val out = store().update { it.copy(wifiSsid = "  Quán  ") }
        assertEquals("Quán", out.wifiSsid)
        val s = store().also { it.ensureLoaded() }
        assertEquals("Quán", s.flow.value.wifiSsid)
    }

    @Test fun `tep hong ve mac dinh`() {
        file.parentFile.mkdirs()
        file.writeText("{không phải json")
        val s = store()
        s.ensureLoaded()
        assertEquals(TabletSettings(), s.flow.value)
        assertTrue(s.flow.value.hideFlagged)
    }
}
