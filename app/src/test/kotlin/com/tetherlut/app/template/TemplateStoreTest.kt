package com.tetherlut.app.template

import com.tetherlut.edit.template.BuiltInTemplates
import com.tetherlut.edit.template.TemplateError
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TemplateStoreTest {
    private lateinit var dir: File
    private val logs = mutableListOf<String>()

    @Before fun setUp() {
        dir = createTempDirectory("tpl").toFile()
    }

    @After fun tearDown() {
        dir.deleteRecursively()
    }

    private fun store() = TemplateStore(dir, { logs += it }, { null })

    private fun json(id: String, name: String = "Mẫu", extra: String = "") =
        """{"id":"$id","name":"$name","width":1000,"height":1500,"cells":[{"x":0,"y":0,"w":1,"h":1,"slot":0}]$extra}"""

    private fun zip(vararg files: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((n, c) in files) {
                z.putNextEntry(ZipEntry(n))
                z.write(c.toByteArray())
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun stream(vararg files: Pair<String, String>) = ByteArrayInputStream(zip(*files))

    private fun templatesDir() = File(dir, "templates")

    @Test
    fun builtInsComeFirstThenImportedByName() {
        val s = store()
        s.importFrom(stream("template.json" to json("zz", "Zebra")))
        s.importFrom(stream("template.json" to json("aa", "Alpha")))
        val all = s.all()
        val builtIns = BuiltInTemplates.all()
        assertEquals(builtIns.map { it.id }, all.take(builtIns.size).map { it.template.id })
        assertTrue(all.take(builtIns.size).all { it.builtIn })
        assertEquals(listOf("Alpha", "Zebra"), all.drop(builtIns.size).map { it.template.name })
        assertTrue(all.drop(builtIns.size).none { it.builtIn })
    }

    @Test
    fun importReplacesSameId() {
        val s = store()
        s.importFrom(stream("template.json" to json("x", "Một")))
        s.importFrom(stream("template.json" to json("x", "Hai")))
        assertEquals(listOf("Hai"), s.all().filter { !it.builtIn }.map { it.template.name })
        assertEquals(listOf("x"), templatesDir().list()!!.toList())
    }

    @Test
    fun builtInIdIsRejectedAndNothingWritten() {
        val id = BuiltInTemplates.all().first().id
        val e = assertThrows(TemplateError::class.java) { store().importFrom(stream("template.json" to json(id))) }
        assertEquals("Trùng mã với mẫu có sẵn: $id", e.message)
        assertTrue(templatesDir().list().isNullOrEmpty())
    }

    @Test
    fun badPackageWritesNothing() {
        val s = store()
        assertThrows(TemplateError::class.java) { s.importFrom(ByteArrayInputStream("not a zip".toByteArray())) }
        assertThrows(TemplateError::class.java) { s.importFrom(stream("a.png" to "x")) }
        val missingImage = json("m", extra = ""","backgroundImage":"thieu.png"""")
        assertThrows(TemplateError::class.java) { s.importFrom(stream("template.json" to missingImage)) }
        assertTrue(templatesDir().list().isNullOrEmpty())
    }

    @Test
    fun importedImagesArePersistedAndDeleteRemovesOnlyImported() {
        val s = store()
        val withBg = json("p", extra = ""","backgroundImage":"bg.png"""")
        val t = s.importFrom(stream("template.json" to withBg, "bg.png" to "PNGDATA"))
        assertEquals("p", t.id)
        assertEquals("PNGDATA", File(templatesDir(), "p/bg.png").readText())
        assertNotNull(s.all().firstOrNull { it.template.id == "p" })
        s.delete(BuiltInTemplates.all().first().id)
        assertEquals(BuiltInTemplates.all().size + 1, s.all().size)
        s.delete("p")
        assertFalse(File(templatesDir(), "p").exists())
        assertEquals(BuiltInTemplates.all().size, s.all().size)
    }

    @Test
    fun deleteIgnoresPathTraversal() {
        val outside = File(dir, "keep").also { it.mkdirs() }
        store().delete("../keep")
        assertTrue(outside.exists())
    }
}
