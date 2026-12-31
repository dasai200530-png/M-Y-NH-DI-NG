package com.tetherlut.app.share

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.tetherlut.app.TetherApp
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.effects.LocalMask
import com.tetherlut.edit.store.Recipe
import com.tetherlut.edit.store.SharedFileException
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SharedFilesTest {
    private val app: TetherApp get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `xuat combo ra tep roi nhap lai, dung lai LUT da co`() = runBlocking {
        val lut = app.withLuts { it.entries.first() }
        val layer = EditLayer(LutRef.Use(lut.id), mapOf(Adjust.EXPOSURE to 12f), locals = listOf(LocalMask.newRadial(1f).copy(color = 40f)))
        app.recipes.save(Recipe("Phố / chiều", layer))
        val file = SharedFiles.exportCombo(app, "Phố / chiều")!!
        assertEquals("Combo-Phố _ chiều.tetherlut", file.name)
        val count = app.withLuts { it.entries.size }
        val incoming = SharedFiles.open(app, Uri.fromFile(file))
        assertEquals("Phố / chiều", incoming.name)
        assertTrue("(2)" in SharedFiles.add(app, incoming))
        assertEquals(layer, app.recipes.list().single { it.name == "Phố / chiều (2)" }.layer)
        assertEquals(count, app.withLuts { it.entries.size })
        assertNull(SharedFiles.exportCombo(app, "không có"))
    }

    @Test
    fun `mo tep cube thi vao nhom LUT tai ve, tep la thi bao`() = runBlocking {
        val cube = File(app.cacheDir, "Phim cũ.cube")
        cube.writeText("LUT_3D_SIZE 2\n" + (0 until 8).joinToString("\n") { "${it and 1} ${(it shr 1) and 1} ${it shr 2}" })
        assertTrue("Phim cũ" in SharedFiles.add(app, SharedFiles.open(app, Uri.fromFile(cube))))
        assertEquals("LUT tải về", app.withLuts { l -> l.groups.single { it.id == l.entries.single { e -> e.name == "Phim cũ" }.groupId }.name })
        cube.writeText("LUT_3D_SIZE 2\n0 0 0")
        assertTrue("không dùng được" in SharedFiles.add(app, SharedFiles.open(app, Uri.fromFile(cube))))
        cube.writeText("abc")
        try {
            SharedFiles.open(app, Uri.fromFile(cube))
            fail()
        } catch (e: SharedFileException) {
            assertTrue(e.messageVi.isNotEmpty())
        }
    }
}
