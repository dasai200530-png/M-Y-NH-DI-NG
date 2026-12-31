package com.tetherlut.edit.store

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.PushStroke
import com.tetherlut.edit.crop.PhotoCrop
import com.tetherlut.edit.effects.LocalKind
import com.tetherlut.edit.effects.LocalMask
import com.tetherlut.edit.effects.LocalStroke
import com.tetherlut.edit.effects.StrokeMode
import com.tetherlut.edit.lut.LutLibrary
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SharedFileTest {
    private val dir: File = createTempDirectory("share").toFile()

    @AfterTest
    fun clean() {
        dir.deleteRecursively()
    }

    private val drawn = LocalMask.newDrawn().copy(strokes = listOf(LocalStroke.of(StrokeMode.FILL, 0.02f, floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f))!!), hue = 20f)
    private val layer = EditLayer(
        lutId = LutRef.Use("abc"), values = mapOf(Adjust.EXPOSURE to 12f), faces = mapOf(1 to mapOf(Adjust.SKIN_SMOOTH to 40f)),
        legStart = 0.6f, crop = PhotoCrop(angle = 3f), locals = listOf(drawn, LocalMask.newRadial(1f).copy(color = 50f, colorHue = 200f)),
        pushes = listOf(PushStroke(0.5f, 0.5f, 0.6f, 0.5f, 0.1f)),
    )

    private fun zip(vararg files: Pair<String, String>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z -> files.forEach { (n, t) -> z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
    }.toByteArray()

    @Test
    fun `gui combo roi mo o may khac thi du moi thu, tru net gan voi mot tam`() {
        val cube = "LUT_3D_SIZE 2\n".toByteArray()
        val c = assertIs<SharedFile.Combo>(SharedFile.read(SharedFile.writeCombo(Recipe("Phố chiều", layer), "Kodak", cube)))
        assertEquals("Phố chiều", c.recipe.name)
        assertEquals("Kodak", c.lutName)
        assertContentEquals(cube, c.lut)
        assertEquals(layer.copy(lutId = c.recipe.layer.lutId, pushes = emptyList()), c.recipe.layer)
        val none = assertIs<SharedFile.Combo>(SharedFile.read(SharedFile.writeCombo(Recipe("a", layer), "Kodak", null)))
        assertNull(none.lut)
        assertNull(none.lutName)
        assertEquals(LutRef.None, none.recipe.layer.lutId)
    }

    @Test
    fun `tep la hoac hong thi bao ro, so vuot khoang thi kep`() {
        for (bad in listOf(ByteArray(0), "xin chao".toByteArray(), zip("a.txt" to "x"), zip("combo.json" to "{"), zip("combo.json" to "[]"))) {
            assertTrue(assertFailsWith<SharedFileException> { SharedFile.read(bad) }.messageVi.isNotEmpty())
        }
        val newer = zip("combo.json" to """{"format":9,"name":"x","layer":{"la":1}}""")
        assertTrue("mới hơn" in assertFailsWith<SharedFileException> { SharedFile.read(newer) }.messageVi)
        val wild = zip("combo.json" to """{"format":1,"name":"  ","layer":{"values":{"EXPOSURE":9999},"crop":{"w":-3,"x":7,"angle":90}}}""")
        val r = assertIs<SharedFile.Combo>(SharedFile.read(wild)).recipe
        assertEquals("Combo", r.name)
        assertEquals(Adjust.EXPOSURE.max, r.layer.values[Adjust.EXPOSURE])
        assertEquals(PhotoCrop(15f, 0.9f, 0f, 0.1f, 1f), r.layer.crop)
        val full = SharedFile.writeCombo(Recipe("a", layer), null, null)
        assertFailsWith<SharedFileException> { SharedFile.read(full.copyOf(full.size / 3)) }
        assertFailsWith<SharedFileException> { SharedFile.readBytes(ByteArray(100).inputStream(), 50) }
    }

    @Test
    fun `nhan ra LUT le va goi LUT`() {
        assertIs<SharedFile.Cube>(SharedFile.read("TITLE \"a\"\n# x\nLUT_3D_SIZE 33\n".toByteArray()))
        assertIs<SharedFile.CubeZip>(SharedFile.read(zip("Goi/a.CUBE" to "x", "readme.txt" to "y")))
    }

    @Test
    fun `them combo trung ten thi danh so, khong de cua minh`() {
        val store = RecipeStore(File(dir, "r.json"))
        store.save(Recipe("Phố", EditLayer()))
        assertEquals("Phố (2)", store.add(Recipe("Phố", layer)))
        assertEquals("Phố (3)", store.add(Recipe("Phố", layer)))
        assertEquals(listOf("Phố", "Phố (2)", "Phố (3)"), store.list().map { it.name })
        assertEquals(layer, store.list()[1].layer)
        assertEquals(EditLayer(), store.list()[0].layer)
    }

    @Test
    fun `LUT kem combo da co san thi dung lai, chua co thi vao nhom rieng`() {
        val a = LutLibrary(File(dir, "a")).apply { load() }
        val b = LutLibrary(File(dir, "b")).apply { load() }
        val sent = a.entries.first()
        val same = b.importShared("tên khác", a.bytes(sent.id)!!, "Từ combo")
        assertEquals(sent.contentHash, same.contentHash)
        assertNull(b.groupByName("Từ combo"))
        val fresh = "LUT_3D_SIZE 2\n" + (0 until 8).joinToString("\n") { "${it and 1} ${(it shr 1) and 1} ${(it shr 2) * 0.9}" }
        val added = b.importShared("Riêng", fresh.toByteArray(), "Từ combo")
        assertEquals("Từ combo", b.groups.single { it.id == added.groupId }.name)
        assertEquals(added.id, b.importShared("Riêng", fresh.toByteArray(), "Từ combo").id)
        assertNull(a.bytes("khong-co"))
    }
}
