package com.tetherlut.app.ai

import com.tetherlut.edit.ai.AiConfig
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class AiStoreTest {
    private lateinit var dir: File

    @Before fun setUp() { dir = Files.createTempDirectory("aistore").toFile() }

    @After fun tearDown() { dir.deleteRecursively() }

    @Test fun recordCallBumpsDayAndMonthAndPersists() {
        val s = AiStore(dir) { }
        s.recordCall("2026-12-12")
        s.recordCall("2026-12-12")
        assertEquals(2, s.usage.value.dayCount)
        assertEquals(2, s.usage.value.monthCount)
        val reloaded = AiStore(dir) { }
        assertEquals(2, reloaded.usage.value.dayCount)
        assertEquals(2, reloaded.usage.value.monthCount)
        assertEquals("2026-12-12", reloaded.usage.value.day)
    }

    @Test fun newDayKeepsMonthCount() {
        val s = AiStore(dir) { }
        s.recordCall("2026-12-12")
        s.recordCall("2026-12-13")
        assertEquals(1, s.usage.value.dayCount)
        assertEquals(2, s.usage.value.monthCount)
    }

    @Test fun corruptFilesFallBackToDefaults() {
        File(dir, "config.json").writeText("{nope")
        File(dir, "usage.json").writeText("")
        val logs = mutableListOf<String>()
        val s = AiStore(dir) { logs.add(it) }
        assertEquals(AiConfig(), s.config())
        assertEquals(0, s.usage.value.monthCount)
        s.recordCall("2026-12-12")
        assertEquals(1, s.usage.value.monthCount)
    }

    @Test fun setConfigSanitizesAndPersists() {
        val s = AiStore(dir) { }
        s.setConfig(AiConfig(suggestModel = "  ", imageModel = " m-img ", monthlyLimit = 999_999))
        val c = AiStore(dir) { }.config()
        assertEquals(AiConfig.DEFAULT_SUGGEST_MODEL, c.suggestModel)
        assertEquals("m-img", c.imageModel)
        assertEquals(10000, c.monthlyLimit)
        s.setConfig(AiConfig(monthlyLimit = -5))
        assertEquals(1, s.config().monthlyLimit)
    }
}
