package com.tetherlut.app.storage

import com.tetherlut.ptp.CapturedImage
import java.io.File
import java.nio.file.Files
import java.util.Random
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AppImageSinkTest {
    private lateinit var dir: File

    @Before fun setUp() { dir = Files.createTempDirectory("sink").toFile() }
    @After fun tearDown() { dir.deleteRecursively() }

    private fun image(name: String, bytes: ByteArray, date: String = "20261210T101500") =
        CapturedImage(name, null, bytes, 6000, 4000, date)

    @Test fun `AppImageSink ghi nguyen byte`() {
        val bytes = ByteArray(1_000_000).also { Random(1).nextBytes(it) }
        val file = AppImageSink(dir).save(image("DSC01234.JPG", bytes))
        assertArrayEquals(bytes, file.readBytes())
        assertEquals("20261210", file.parentFile.name)
        assertTrue(dir.walkTopDown().none { it.name.endsWith(".part") })
    }

    @Test fun `AppImageSink trung ten`() {
        val sink = AppImageSink(dir)
        val a = sink.save(image("DSC01234.JPG", byteArrayOf(1)))
        val b = sink.save(image("DSC01234.JPG", byteArrayOf(2)))
        val c = sink.save(image("DSC01234.JPG", byteArrayOf(3)))
        assertEquals("DSC01234.JPG", a.name)
        assertEquals("DSC01234_1.JPG", b.name)
        assertEquals("DSC01234_2.JPG", c.name)
        assertArrayEquals(byteArrayOf(1), a.readBytes())
        assertArrayEquals(byteArrayOf(2), b.readBytes())
    }

    @Test fun `AppImageSink ngay hong dung ngay hom nay va ten khong an toan bi lam sach`() {
        val file = AppImageSink(dir).save(image("../evil.JPG", byteArrayOf(1), date = ""))
        assertEquals(dir.canonicalPath, file.parentFile.parentFile.canonicalPath)
        assertEquals("evil.JPG", file.name)
        assertTrue(file.parentFile.name.matches(Regex("\\d{8}")))
    }
}
