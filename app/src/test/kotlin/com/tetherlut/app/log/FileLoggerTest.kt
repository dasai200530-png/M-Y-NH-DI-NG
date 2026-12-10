package com.tetherlut.app.log

import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FileLoggerTest {
    private lateinit var dir: File

    @Before fun setUp() { dir = Files.createTempDirectory("log").toFile() }
    @After fun tearDown() { dir.deleteRecursively() }

    @Test fun `FileLogger ghi dong co thoi gian`() {
        val f = File(dir, "logs/log.txt")
        FileLogger(f).log("xin chào")
        assertTrue(f.readText().matches(Regex("\\d{2}:\\d{2}:\\d{2}\\.\\d{3} xin chào\n")))
    }

    @Test fun `FileLogger xoay vong`() {
        val f = File(dir, "log.txt")
        val logger = FileLogger(f)
        val line = "x".repeat(1000)
        repeat(6000) { logger.log(line) }
        assertTrue(File(dir, "log.1").exists())
        assertTrue(f.length() < 5L * 1024 * 1024)
    }

    @Test fun `FileLogger tinh kich thuoc theo byte UTF-8`() {
        val f = File(dir, "log.txt")
        val logger = FileLogger(f, maxBytes = 1000)
        val line = "ế".repeat(100) // 300 byte UTF-8, 100 ký tự
        repeat(20) { logger.log(line) }
        assertTrue(File(dir, "log.1").exists())
        assertTrue(f.length() <= 1000)
    }

    @Test fun `FileLogger an toan khi nhieu luong`() {
        val f = File(dir, "log.txt")
        val logger = FileLogger(f)
        val pool = Executors.newFixedThreadPool(8)
        repeat(8) { t -> pool.execute { repeat(200) { logger.log("t$t-$it") } } }
        pool.shutdown()
        pool.awaitTermination(10, TimeUnit.SECONDS)
        val lines = f.readLines()
        assertEquals(1600, lines.size)
        assertTrue(lines.all { it.matches(Regex("\\d{2}:\\d{2}:\\d{2}\\.\\d{3} t\\d-\\d+")) })
    }
}
