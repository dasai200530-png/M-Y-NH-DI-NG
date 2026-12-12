package com.tetherlut.edit.template

import com.tetherlut.edit.EditJson
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class TemplateZipTest {
    private fun template(bg: String? = null) = Template(
        id = "pkg", name = "Gói", width = 800, height = 800, backgroundImage = bg,
        cells = listOf(TemplateCell(0.1f, 0.1f, 0.8f, 0.8f, 0)),
    )

    private fun json(t: Template) = EditJson.encodeToString(Template.serializer(), t).toByteArray()

    private fun zip(entries: List<Pair<String, ByteArray>>, level: Int = 6): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z ->
            z.setLevel(level)
            entries.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() }
        }
        return bos.toByteArray()
    }

    private fun read(bytes: ByteArray) = TemplateZip.read(ByteArrayInputStream(bytes))

    private fun assertError(bytes: ByteArray): TemplateError {
        val e = assertFailsWith<TemplateError> { read(bytes) }
        assertTrue(e.message!!.isNotBlank())
        return e
    }

    @Test
    fun validPackageReads() {
        val png = byteArrayOf(1, 2, 3)
        val pkg = read(zip(listOf("template.json" to json(template("bg.PNG")), "bg.PNG" to png)))
        assertEquals("pkg", pkg.template.id)
        assertEquals(setOf("bg.PNG"), pkg.images.keys)
        assertTrue(png.contentEquals(pkg.images.getValue("bg.PNG")))
    }

    @Test fun pathTraversalRejected() =
        assertError(zip(listOf("template.json" to json(template()), "../a.png" to byteArrayOf(1))))

    @Test fun subfolderRejected() =
        assertError(zip(listOf("template.json" to json(template()), "d/a.png" to byteArrayOf(1))))

    @Test fun backslashRejected() =
        assertError(zip(listOf("template.json" to json(template()), "d\\a.png" to byteArrayOf(1))))

    @Test fun missingTemplateJson() = assertError(zip(listOf("a.png" to byteArrayOf(1))))

    @Test fun badJson() = assertError(zip(listOf("template.json" to "{nope".toByteArray())))

    @Test fun referencedImageMissing() = assertError(zip(listOf("template.json" to json(template("bg.png")))))

    @Test fun invalidTemplateRejected() =
        assertError(zip(listOf("template.json" to json(template().copy(width = 10)))))

    @Test fun nonImageEntryRejected() =
        assertError(zip(listOf("template.json" to json(template()), "run.exe" to byteArrayOf(1))))

    @Test fun notAZip() = assertError("hello".toByteArray())

    @Test fun tooManyEntries() {
        val e = listOf("template.json" to json(template())) + (1..40).map { "i$it.png" to byteArrayOf(1) }
        assertError(zip(e))
    }

    @Test
    fun entryOver8MbRejectedEvenWhenTiny() {
        // 9 MB of zeros compresses to a few KB: the limit must come from counting decompressed bytes.
        val big = ByteArray(9 * 1024 * 1024)
        val z = zip(listOf("template.json" to json(template()), "big.png" to big), level = 9)
        assertTrue(z.size < 100_000)
        assertError(z)
    }

    @Test
    fun totalOver40MbRejected() {
        val chunk = ByteArray(7 * 1024 * 1024)
        val entries = listOf("template.json" to json(template())) + (1..6).map { "i$it.png" to chunk }
        assertError(zip(entries, level = 9))
    }

    @Test
    fun compressedStreamOver20MbRejected() {
        val rnd = Random(1)
        val entries = (1..3).map { "i$it.png" to rnd.nextBytes(7 * 1024 * 1024) }
        val z = zip(listOf("template.json" to json(template())) + entries)
        assertTrue(z.size > 20 * 1024 * 1024)
        assertError(z)
    }
}
